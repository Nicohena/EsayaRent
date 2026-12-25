import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
  errorResponse,
  jsonResponse,
  successEnvelope,
} from "./errors";
import { createFirestoreClient } from "./firebase";
import type { AuthContext, Env, FirestoreDocument } from "./types";

const DOCUMENT_ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const PUBLIC_BOOKABLE_STATUSES = new Set(["APPROVED", "AVAILABLE"]);

function randomId(byteCount = 16): string {
  const bytes = crypto.getRandomValues(new Uint8Array(byteCount));
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

/**
 * POST /bookings/request — creates a FREE viewing/booking request for a renter.
 * No Chapa payment is charged to renters.
 */
export async function handleCreateBookingRequest(
  request: Request,
  auth: AuthContext,
  env: Env,
): Promise<Response> {
  try {
    let parsed: unknown;
    try {
      parsed = await request.json();
    } catch {
      throw new ValidationError("The request body must be valid JSON.");
    }
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      throw new ValidationError("The request body must be a JSON object.");
    }
    const body = parsed as Record<string, unknown>;
    const propertyId = typeof body.propertyId === "string" ? body.propertyId.trim() : "";
    if (!DOCUMENT_ID_PATTERN.test(propertyId)) {
      throw new ValidationError("propertyId is required.");
    }

    const firestore = createFirestoreClient(env);
    const renter = await firestore.getDocument(`users/${auth.uid}`);
    const verificationLevel = typeof renter?.verificationLevel === "string"
      ? renter.verificationLevel.toUpperCase()
      : "BASIC";
    if (verificationLevel !== "ID_VERIFIED" && verificationLevel !== "FULLY_VERIFIED") {
      throw new ForbiddenError("Identity verification is required before requesting a booking.");
    }

    const property = await firestore.getDocument(`properties/${propertyId}`);
    if (!property) throw new NotFoundError("Property not found.");

    const status = typeof property.status === "string" ? property.status.toUpperCase() : "";
    if (!PUBLIC_BOOKABLE_STATUSES.has(status)) {
      throw new ValidationError("This property is not available for requests.");
    }
    const ownerId = typeof property.ownerId === "string" ? property.ownerId : "";
    if (ownerId === auth.uid) {
      throw new ForbiddenError("You cannot request your own property.");
    }

    const user = await firestore.getDocument(`users/${auth.uid}`);
    if (!user) throw new NotFoundError("User profile not found.");

    const images = Array.isArray(property.images)
      ? property.images.filter((i): i is string => typeof i === "string" && i.length > 0)
      : [];
    const now = Date.now();
    const bookingId = randomId();
    const startDate =
      typeof body.startDate === "number" && Number.isFinite(body.startDate)
        ? Math.trunc(body.startDate)
        : now;
    const requestedDays =
      typeof body.days === "number" && Number.isInteger(body.days) && body.days >= 1 && body.days <= 365
        ? body.days
        : null;
    const endDate =
      requestedDays !== null
        ? startDate + requestedDays * 86_400_000
        : typeof body.endDate === "number" && Number.isFinite(body.endDate) && body.endDate > startDate
          ? Math.trunc(body.endDate)
          : startDate + 86_400_000;
    const days = Math.max(1, Math.round((endDate - startDate) / 86_400_000));

    const existingBookings = await firestore.queryCollection("bookings", {
      whereEquals: { field: "propertyId", value: propertyId },
      limit: 200,
    });

    const hasOverlap = existingBookings.some((other) => {
      const st = typeof other.data.status === "string" ? other.data.status.toUpperCase() : "";
      if (st !== "PENDING" && st !== "CONFIRMED" && st !== "COMPLETED") return false;
      const otherStart = typeof other.data.startDate === "number" ? other.data.startDate : null;
      const otherEnd = typeof other.data.endDate === "number" ? other.data.endDate : null;
      if (otherStart !== null && otherEnd !== null) {
        return startDate < otherEnd && otherStart < endDate;
      }
      return false;
    });

    if (hasOverlap) {
      throw new ValidationError("A request or reservation already exists for the selected dates.");
    }

    const pricePerDay =
      typeof property.pricePerMonth === "number" && Number.isFinite(property.pricePerMonth) && property.pricePerMonth > 0
        ? Math.trunc(property.pricePerMonth)
        : 0;
    const stayAmount = pricePerDay * days;
    const serviceFee = Math.ceil(stayAmount * 0.03);
    const totalPrice = stayAmount + serviceFee;

    const booking: FirestoreDocument = {
      propertyId,
      propertyTitle: typeof property.title === "string" ? property.title : "",
      propertyImageUrl: images[0] ?? "",
      userId: auth.uid,
      renterName: typeof user.fullName === "string" ? user.fullName : (typeof user.name === "string" ? user.name : "Renter"),
      renterEmail: typeof user.email === "string" ? user.email : "",
      renterPhone: typeof user.phone === "string" ? user.phone : (typeof user.phoneNumber === "string" ? user.phoneNumber : ""),
      ownerId,
      startDate,
      endDate,
      numberOfDays: days,
      stayAmount,
      serviceFee,
      ownerNet: stayAmount,
      totalPrice,
      currency: "ETB",
      status: "PENDING",
      paymentStatus: "UNPAID",
      createdAt: now,
      updatedAt: now,
    };

    await firestore.patchDocument(`bookings/${bookingId}`, booking);
    return jsonResponse(
      successEnvelope({
        bookingId,
        propertyId,
        status: "PENDING",
        paymentStatus: "UNPAID",
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
}
