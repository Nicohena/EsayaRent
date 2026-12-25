import {
  getPaymentMismatchReason,
  verifyPayment,
} from "./chapa";
import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
  errorResponse,
  jsonResponse,
  successEnvelope,
} from "./errors";
import { createFirestoreClient } from "./firebase";
import { CURRENCY } from "./listingFees";
import type { AuthContext, Env, FirestoreDocument } from "./types";

const DOCUMENT_ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const DAY_MS = 86_400_000;

// Historical amount retained only to verify membership payments created before
// paid membership was removed. New intents are disabled below.
const LEGACY_MEMBERSHIP_FEE_ETB = 50;
const LEGACY_MEMBERSHIP_FEE_CENTS = LEGACY_MEMBERSHIP_FEE_ETB * 100;
export const MEMBERSHIP_TERM_DAYS = 365;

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

export interface MembershipPaymentState {
  txRef: string;
  userId: string;
  status: string;
  amount: number;
  currency: string;
  rawStatus?: string;
  mismatchReason?: string;
  membershipExpiresAt?: number;
}

export async function handleMembershipIntent(
  _request: Request,
  _auth: AuthContext,
  _env: Env,
): Promise<Response> {
  return jsonResponse(
    {
      ok: false,
      data: null,
      error: {
        code: "VALIDATION_ERROR",
        message: "Renter membership is free. No payment is required.",
      },
    },
    410,
  );
}

/**
 * Re-verifies a renter membership payment with Chapa and applies the trusted
 * Firestore patches. Shared by the poll route and the Chapa webhook.
 */
export async function verifyAndApplyMembershipPayment(
  firestore: ReturnType<typeof createFirestoreClient>,
  env: Env,
  txRefParam: string,
  existingLedger?: FirestoreDocument | null,
): Promise<MembershipPaymentState> {
  const txRef = requireDocumentId(txRefParam, "txRef");
  const ledger = existingLedger ?? await firestore.getDocument(`membership_payments/${txRef}`);
  if (!ledger) throw new NotFoundError("Membership payment not found.");

  const userId = requireDocumentId(ledger.userId, "userId");
  const amountEtb = nonNegativeInt(ledger.amount) || LEGACY_MEMBERSHIP_FEE_ETB;
  const base = { txRef, userId, amount: amountEtb, currency: CURRENCY };

  if (ledger.status === "PAID") {
    return {
      ...base,
      status: "PAID",
      membershipExpiresAt: nonNegativeInt(ledger.membershipExpiresAt) || undefined,
    };
  }

  const chapaRef =
    typeof ledger.chapaReference === "string" && ledger.chapaReference.length > 0
      ? ledger.chapaReference
      : txRef;
  const verification = await verifyPayment(env, chapaRef);
  const amountCents = nonNegativeInt(ledger.amountCents) || LEGACY_MEMBERSHIP_FEE_CENTS;
  const mismatchReason = getPaymentMismatchReason(verification, {
    amountCents,
    currency: CURRENCY,
    merchantReference: verification.merchantReference ? txRef : undefined,
  });

  if (mismatchReason !== null) {
    console.warn("membership_payment_verify_mismatch", {
      txRef,
      chapaRef,
      mismatchReason,
      rawStatus: verification.status ?? "PENDING",
      expectedAmountCents: amountCents,
      actualAmount: verification.amount ?? null,
      serviceFee: verification.serviceFee ?? null,
      expectedCurrency: CURRENCY,
      actualCurrency: verification.currency ?? null,
      actualMerchantRef: verification.merchantReference ?? null,
    });
    return {
      ...base,
      status: "PENDING",
      rawStatus: verification.status ?? "PENDING",
      mismatchReason,
    };
  }

  const user = await firestore.getDocument(`users/${userId}`);
  if (!user) throw new NotFoundError("User profile not found.");

  const now = Date.now();
  const currentExpiry = nonNegativeInt(user.membershipExpiresAt);
  const periodStart = Math.max(now, currentExpiry);
  const membershipExpiresAt = periodStart + MEMBERSHIP_TERM_DAYS * DAY_MS;

  await firestore.commitPatches([
    {
      path: `membership_payments/${txRef}`,
      data: { status: "PAID", verifiedAt: now, membershipExpiresAt, updatedAt: now },
    },
    {
      path: `users/${userId}`,
      data: {
        membershipStatus: "ACTIVE",
        membershipExpiresAt,
        membershipPaidAt: now,
        membershipTxRef: txRef,
        updatedAt: now,
      },
    },
  ]);

  return { ...base, status: "PAID", membershipExpiresAt };
}

export async function handleGetMembershipPayment(
  _request: Request,
  auth: AuthContext,
  env: Env,
  txRefParam: string,
): Promise<Response> {
  try {
    const txRef = requireDocumentId(txRefParam, "txRef");
    const firestore = createFirestoreClient(env);
    const ledger = await firestore.getDocument(`membership_payments/${txRef}`);
    if (!ledger) throw new NotFoundError("Membership payment not found.");
    if (ledger.userId !== auth.uid && !auth.admin) {
      throw new ForbiddenError("You are not authorized to view this payment.");
    }

    const state = await verifyAndApplyMembershipPayment(firestore, env, txRef, ledger);
    return jsonResponse(successEnvelope(state));
  } catch (error) {
    return errorResponse(error);
  }
}
