import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
  errorResponse,
  jsonResponse,
  successEnvelope,
} from "./errors";
import { createFirestoreClient } from "./firebase";
import {
  CURRENCY,
  computeCancellationRefund,
  type ListingLedgerType,
} from "./listingFees";
import type { AuthContext, Env, FirestoreDocument } from "./types";

const DOCUMENT_ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const RE_LIST_GRACE_MS = 24 * 60 * 60 * 1000;

function bookingEndTime(data: FirestoreDocument): number | null {
  for (const value of [data.checkOutDate, data.endDate]) {
    if (typeof value === "number" && Number.isFinite(value) && value > 0) {
      return Math.trunc(value);
    }
  }
  return null;
}

function requireDocumentId(value: unknown, field: string): string {
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new ValidationError(`${field} is required.`);
  }
  const id = value.trim();
  if (!DOCUMENT_ID_PATTERN.test(id)) {
    throw new ValidationError(`${field} contains invalid characters.`);
  }
  return id;
}

function nonNegativeInt(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) && value >= 0
    ? Math.trunc(value)
    : 0;
}

function randomId(byteCount = 8): string {
  const bytes = crypto.getRandomValues(new Uint8Array(byteCount));
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function requireOwnedProperty(
  firestore: ReturnType<typeof createFirestoreClient>,
  propertyId: string,
  uid: string,
): Promise<FirestoreDocument> {
  const property = await firestore.getDocument(`properties/${propertyId}`);
  if (!property) throw new NotFoundError("Property not found.");
  if (property.ownerId !== uid) {
    throw new ForbiddenError("You do not own this property.");
  }
  return property;
}

export async function handleCancelListing(
  _request: Request,
  auth: AuthContext,
  env: Env,
  propertyIdParam: string,
): Promise<Response> {
  try {
    const propertyId = requireDocumentId(propertyIdParam, "propertyId");
    const firestore = createFirestoreClient(env);
    const property = await requireOwnedProperty(firestore, propertyId, auth.uid);

    if (property.status === "CANCELLED") {
      throw new ValidationError("This listing is already cancelled.");
    }

    const paidTotal = nonNegativeInt(property.listingFeePaidTotal);
    const refundAmount = computeCancellationRefund(paidTotal);
    const now = Date.now();
    const patches: Array<{ path: string; data: FirestoreDocument }> = [
      {
        path: `properties/${propertyId}`,
        data: {
          status: "CANCELLED",
          listingPaymentStatus: refundAmount > 0 ? "REFUNDED" : "UNPAID",
          listingFeePaidTotal: 0,
          cancelledAt: now,
          updatedAt: now,
        },
      },
    ];

    const refundTxRef = refundAmount > 0 ? `RC-${randomId(8)}` : null;
    if (refundTxRef) {
      patches.push({
        path: `listing_payments/${refundTxRef}`,
        data: {
          txRef: refundTxRef,
          propertyId,
          ownerId: auth.uid,
          type: "CANCELLATION_REFUND" satisfies ListingLedgerType,
          status: "REFUNDED",
          simulated: true,
          amount: refundAmount,
          currency: CURRENCY,
          createdAt: now,
          updatedAt: now,
        },
      });
    }

    await firestore.commitPatches(patches);
    return jsonResponse(
      successEnvelope({
        propertyId,
        status: "CANCELLED",
        refundTxRef,
        refundAmount,
        currency: CURRENCY,
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
}


export async function handleResubmitListing(
  _request: Request,
  auth: AuthContext,
  env: Env,
  propertyIdParam: string,
): Promise<Response> {
  try {
    const propertyId = requireDocumentId(propertyIdParam, "propertyId");
    const firestore = createFirestoreClient(env);
    const property = await requireOwnedProperty(firestore, propertyId, auth.uid);

    // Older listings may be fee-exempt (`FREE`) or may have a paid fee total
    // without the newer payment-status field. The fee total is Worker-owned,
    // so it is safe to use as a compatibility signal here.
    const paymentStatus =
      typeof property.listingPaymentStatus === "string"
        ? property.listingPaymentStatus.trim().toUpperCase()
        : "";
    const feeIsSettledOrExempt =
      paymentStatus === "PAID" ||
      paymentStatus === "FREE" ||
      nonNegativeInt(property.listingFeePaidTotal) > 0;
    if (!feeIsSettledOrExempt) {
      throw new ValidationError("Pay the one-time listing fee before submitting for review.");
    }
    const currentStatus =
      typeof property.status === "string" ? property.status.trim().toUpperCase() : "";
    // The client can retry after a timeout or while its Firestore listener is
    // catching up. Resubmitting an already queued listing is safely idempotent.
    if (currentStatus === "PENDING_REVIEW") {
      return jsonResponse(successEnvelope({ propertyId, status: "PENDING_REVIEW" }));
    }
    if (currentStatus !== "CHANGES_REQUESTED") {
      throw new ValidationError("Only listings with requested changes can be resubmitted.");
    }

    await firestore.patchDocument(
      `properties/${propertyId}`,
      { status: "PENDING_REVIEW", adminComment: null, updatedAt: Date.now() },
      ["status", "adminComment", "updatedAt"],
    );

    return jsonResponse(
      successEnvelope({
        propertyId,
        status: "PENDING_REVIEW",
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
}

export async function handleReListListing(
  _request: Request,
  auth: AuthContext,
  env: Env,
  propertyIdParam: string,
): Promise<Response> {
  try {
    const propertyId = requireDocumentId(propertyIdParam, "propertyId");
    const firestore = createFirestoreClient(env);
    const property = await requireOwnedProperty(firestore, propertyId, auth.uid);

    const status = String(property.status || "").toUpperCase();
    if (status !== "RESERVED" && status !== "RENTED") {
      throw new ValidationError("Only reserved or rented listings can be re-listed.");
    }

    const now = Date.now();
    const bookings = await firestore.queryCollection("bookings", {
      whereEquals: { field: "propertyId", value: propertyId },
      limit: 200,
    });
    const hasBlockingStay = bookings.some((entry) => {
      const bookingStatus =
        typeof entry.data.status === "string" ? entry.data.status.toUpperCase() : "";
      if (bookingStatus === "CONFIRMED") return true;
      if (bookingStatus !== "COMPLETED") return false;
      const endTime = bookingEndTime(entry.data);
      return endTime !== null && endTime + RE_LIST_GRACE_MS > now;
    });
    if (hasBlockingStay) {
      throw new ValidationError(
        "This property still has an active stay or a 24-hour checkout grace period.",
      );
    }

    await firestore.patchDocument(
      `properties/${propertyId}`,
      {
        status: "APPROVED",
        updatedAt: now,
      },
      ["status", "updatedAt"],
    );

    return jsonResponse(
      successEnvelope({
        propertyId,
        status: "APPROVED",
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
}
