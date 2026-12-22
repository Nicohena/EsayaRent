import {
  createHostedCheckout,
  createIdempotencyKey,
  createMerchantReference,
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

export const MEMBERSHIP_FEE_ETB = 50;
export const MEMBERSHIP_FEE_CENTS = MEMBERSHIP_FEE_ETB * 100;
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

function httpsEnvUrl(value: unknown): string | undefined {
  return typeof value === "string" && /^https:\/\//i.test(value.trim())
    ? value.trim()
    : undefined;
}

export type MembershipAccess = "NOT_REQUIRED" | "LEGACY" | "ACTIVE" | "INACTIVE";

/**
 * Owners pay the listing fee instead of renter membership. Existing renter
 * profiles created before membership existed have no status field and stay
 * grandfathered; new renters start as PENDING until they pay.
 */
export function membershipAccessStatus(
  user: FirestoreDocument,
  now = Date.now(),
): MembershipAccess {
  if (user.isOwner === true || user.isAdmin === true) return "NOT_REQUIRED";
  const status =
    typeof user.membershipStatus === "string" ? user.membershipStatus.trim().toUpperCase() : "";
  if (!status) return "LEGACY";
  if (status === "ACTIVE" && nonNegativeInt(user.membershipExpiresAt) > now) return "ACTIVE";
  return "INACTIVE";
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
  auth: AuthContext,
  env: Env,
): Promise<Response> {
  try {
    const firestore = createFirestoreClient(env);
    const user = await firestore.getDocument(`users/${auth.uid}`);
    if (!user) throw new NotFoundError("User profile not found.");
    if (user.isOwner === true || user.isAdmin === true) {
      throw new ValidationError("Owners and admins do not need renter membership.");
    }

    const txRef = createMerchantReference("RM");
    const now = Date.now();
    const ledgerEntry: FirestoreDocument = {
      txRef,
      userId: auth.uid,
      status: "INITIATED",
      amount: MEMBERSHIP_FEE_ETB,
      amountCents: MEMBERSHIP_FEE_CENTS,
      currency: CURRENCY,
      termDays: MEMBERSHIP_TERM_DAYS,
      createdAt: now,
      updatedAt: now,
    };

    await firestore.patchDocument(`membership_payments/${txRef}`, ledgerEntry);

    const checkout = await createHostedCheckout(env, {
      amountCents: MEMBERSHIP_FEE_CENTS,
      currency: CURRENCY,
      merchantReference: txRef,
      idempotencyKey: createIdempotencyKey(`membership-${auth.uid}-${txRef}`),
      customer: auth.email ? { email: auth.email } : undefined,
      returnUrl: httpsEnvUrl(env.CHAPA_RETURN_URL),
      customization: {
        title: "RentEasy Renter Membership",
        description: `Annual renter membership (${MEMBERSHIP_TERM_DAYS} days)`,
      },
    });

    await firestore.patchDocument(
      `membership_payments/${txRef}`,
      {
        checkoutUrl: checkout.checkoutUrl,
        chapaReference: checkout.chapaReference ?? "",
        updatedAt: Date.now(),
      },
      ["checkoutUrl", "chapaReference", "updatedAt"],
    );

    return jsonResponse(
      successEnvelope({
        txRef,
        checkoutUrl: checkout.checkoutUrl,
        amount: MEMBERSHIP_FEE_ETB,
        currency: CURRENCY,
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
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
  const amountEtb = nonNegativeInt(ledger.amount) || MEMBERSHIP_FEE_ETB;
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
  const amountCents = nonNegativeInt(ledger.amountCents) || MEMBERSHIP_FEE_CENTS;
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
