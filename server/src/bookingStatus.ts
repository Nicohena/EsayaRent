import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
  WorkerError,
  jsonResponse,
  successEnvelope,
} from "./errors";
import { enqueueNotification, sendFcmNotification, type NotificationPayload } from "./fcm";
import { createFirestoreClient } from "./firebase";
import type { AuthContext, Env, FirestoreDocument } from "./types";

const DOCUMENT_ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const CLIENT_STATUS_UPDATES = new Set(["CONFIRMED", "COMPLETED", "CANCELLED"]);

function requireString(value: unknown, field: string): string {
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new ValidationError(`${field} is required.`);
  }
  return value.trim();
}

async function readJsonObject(request: Request): Promise<Record<string, unknown>> {
  let parsed: unknown;
  try {
    parsed = await request.json();
  } catch {
    throw new ValidationError("The request body must be valid JSON.");
  }
  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    throw new ValidationError("The request body must be a JSON object.");
  }
  return parsed as Record<string, unknown>;
}

function notEligible(message: string): WorkerError {
  return new WorkerError("BOOKING_NOT_ELIGIBLE", 409, message);
}

function parseDateValue(primary: unknown, secondary: unknown): number | null {
  if (typeof primary === "number" && Number.isFinite(primary) && primary > 0) return Math.trunc(primary);
  if (typeof secondary === "number" && Number.isFinite(secondary) && secondary > 0) return Math.trunc(secondary);
  return null;
}

/** Best-effort push/outbox delivery; the status transition has already been committed. */
async function deliverNotification(env: Env, payload: NotificationPayload): Promise<void> {
  try {
    const res = await sendFcmNotification(env, payload);
    if (res.sent === 0) await enqueueNotification(env, payload);
  } catch {
    try {
      await enqueueNotification(env, payload);
    } catch {
      // Notification delivery is best-effort.
    }
  }
}

/**
 * Trusted booking status transition. Owners may confirm or cancel, renters may cancel or
 * check out once the stay has ended, and participants/admins may cancel. Firestore rules
 * allow no direct client writes to bookings.
 */
export async function handleBookingStatus(
  request: Request,
  auth: AuthContext,
  env: Env,
  bookingId: string,
): Promise<Response> {
  const id = requireString(bookingId, "bookingId");
  if (!DOCUMENT_ID_PATTERN.test(id)) {
    throw new ValidationError("Invalid booking id.");
  }

  const body = await readJsonObject(request);
  const status = requireString(body.status, "status").toUpperCase();
  if (!CLIENT_STATUS_UPDATES.has(status)) {
    throw new ValidationError("Unsupported booking status.");
  }

  const firestore = createFirestoreClient(env);
  const path = `bookings/${id}`;
  const booking = await firestore.getDocument(path);
  if (!booking) throw new NotFoundError("Booking not found.");

  const renterId = typeof booking.userId === "string" ? booking.userId : "";
  const ownerId = typeof booking.ownerId === "string" ? booking.ownerId : "";
  const currentStatus = typeof booking.status === "string" ? booking.status.toUpperCase() : "";
  const uid = requireString(auth.uid, "uid");
  const isRenter = renterId === uid;
  const isOwner = ownerId === uid;

  if (status === "CONFIRMED") {
    if (!isOwner && !auth.admin) {
      throw new ForbiddenError("Only the property owner can confirm a booking.");
    }
    if (currentStatus !== "PENDING") {
      throw notEligible("Only a pending booking can be confirmed.");
    }
  } else if (status === "COMPLETED") {
    if (!isOwner && !isRenter && !auth.admin) {
      throw new ForbiddenError("Only the renter or property owner can complete this stay.");
    }
    if (currentStatus !== "CONFIRMED") {
      throw notEligible("This booking must be in progress before completing checkout.");
    }
    if (isRenter && !isOwner && !auth.admin) {
      const stayEnd = parseDateValue(booking.checkOutDate, booking.endDate);
      if (stayEnd === null) {
        throw notEligible("This booking has no checkout date yet.");
      }
      if (Date.now() < stayEnd) {
        throw notEligible("You can complete this stay only after the checkout date.");
      }
    }
  } else {
    if (!isRenter && !isOwner && !auth.admin) {
      throw new ForbiddenError("Only the renter or property owner can cancel a booking.");
    }
    if (currentStatus !== "PENDING" && currentStatus !== "CONFIRMED") {
      throw notEligible("This booking can no longer be cancelled.");
    }
  }

  const propertyId = typeof booking.propertyId === "string" ? booking.propertyId.trim() : "";
  if (status === "CONFIRMED" && propertyId && DOCUMENT_ID_PATTERN.test(propertyId)) {
    const existingBookings = await firestore.queryCollection("bookings", {
      whereEquals: { field: "propertyId", value: propertyId },
      limit: 200,
    });
    const targetStart = parseDateValue(booking.checkInDate, booking.startDate);
    const targetEnd = parseDateValue(booking.checkOutDate, booking.endDate);
    const hasOverlap = existingBookings.some((other) => {
      if (other.id === id) return false;
      const otherStatus = typeof other.data.status === "string" ? other.data.status.toUpperCase() : "";
      if (otherStatus !== "CONFIRMED" && otherStatus !== "COMPLETED") return false;
      const otherStart = parseDateValue(other.data.checkInDate, other.data.startDate);
      const otherEnd = parseDateValue(other.data.checkOutDate, other.data.endDate);
      if (targetStart !== null && targetEnd !== null && otherStart !== null && otherEnd !== null) {
        return targetStart < otherEnd && otherStart < targetEnd;
      }
      // Fail closed: bookings without usable dates cannot prove they do not overlap.
      return true;
    });
    if (hasOverlap) {
      throw notEligible("This property already has a confirmed booking for the selected dates.");
    }
  }

  const updatedAt = new Date().toISOString();
  const propertyTitle = typeof booking.propertyTitle === "string" ? booking.propertyTitle : "your booking";
  const patches: Array<{ path: string; data: FirestoreDocument }> = [
    {
      path,
      data: {
        status,
        statusUpdatedAt: updatedAt,
        statusUpdatedBy: uid,
      },
    },
  ];

  if (propertyId && DOCUMENT_ID_PATTERN.test(propertyId)) {
    const property = await firestore.getDocument(`properties/${propertyId}`);
    if (property) {
      if (status === "COMPLETED") {
        const currentRentCount =
          typeof property.rentCount === "number" && Number.isFinite(property.rentCount)
            ? Math.max(0, Math.trunc(property.rentCount))
            : 0;
        patches.push({
          path: `properties/${propertyId}`,
          data: {
            status: "RESERVED",
            rentCount: currentRentCount + 1,
            updatedAt: Date.now(),
          },
        });
      } else if (
        status === "CANCELLED" &&
        currentStatus === "CONFIRMED" &&
        String(property.status || "").toUpperCase() === "RESERVED"
      ) {
        patches.push({
          path: `properties/${propertyId}`,
          data: { status: "APPROVED", updatedAt: Date.now() },
        });
      }
    }
  }

  await firestore.commitPatches(patches);

  if (renterId) {
    const title = status === "CONFIRMED"
      ? `RentEasy: Request accepted (${propertyTitle})`
      : status === "COMPLETED"
        ? `RentEasy: Booking completed (${propertyTitle})`
        : `RentEasy: Booking cancelled (${propertyTitle})`;
    const message = status === "CONFIRMED"
      ? `The owner accepted your request for "${propertyTitle}". Your booking is in progress — arrange a visit to confirm.`
      : status === "COMPLETED"
        ? `Your stay at "${propertyTitle}" is complete. You can now leave a review.`
        : `Your booking request for "${propertyTitle}" was cancelled.`;
    const notifPayload: NotificationPayload = {
      userId: renterId,
      eventType: "BOOKING_STATUS",
      title,
      body: message,
      data: { bookingId: id, status, sender: "RentEasy" },
    };
    await deliverNotification(env, notifPayload);

    if (status === "COMPLETED" && ownerId && ownerId !== renterId) {
      await deliverNotification(env, {
        userId: ownerId,
        eventType: "BOOKING_STATUS",
        title: `RentEasy: Guest checked out (${propertyTitle})`,
        body: `The stay at "${propertyTitle}" has been marked as completed. You can re-list it after the 24-hour checkout grace period.`,
        data: { bookingId: id, status, sender: "RentEasy" },
      });
    }
  }

  return jsonResponse(successEnvelope({ id, status, updatedAt }));
}
