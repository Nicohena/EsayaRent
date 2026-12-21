import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
  errorResponse,
  jsonResponse,
  successEnvelope,
} from "./errors";
import { createFirestoreClient } from "./firebase";
import { membershipAccessStatus } from "./membership";
import type { AuthContext, Env } from "./types";

const DOCUMENT_ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;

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

function isOwnerProfile(document: Record<string, unknown>): boolean {
  if (document.isOwner === true) return true;
  const role = typeof document.role === "string" ? document.role.trim().toUpperCase() : "";
  return role === "OWNER";
}

/**
 * GET /owners/{ownerId}/contact — returns an owner's phone number only to
 * privileged accounts or renters with an active yearly membership. Inactive
 * renters must not be able to bypass membership by contacting owners outside
 * the app, so access is denied server-side as well as in the app UI.
 */
export async function handleGetOwnerContact(
  _request: Request,
  auth: AuthContext,
  env: Env,
  ownerIdParam: string,
): Promise<Response> {
  try {
    const ownerId = requireDocumentId(ownerIdParam, "ownerId");
    const firestore = createFirestoreClient(env);

    const caller = await firestore.getDocument(`users/${auth.uid}`);
    if (!caller) throw new NotFoundError("User profile not found.");

    const callerIsPrivileged =
      auth.admin || caller.isAdmin === true || caller.isOwner === true;
    if (!callerIsPrivileged && membershipAccessStatus(caller) === "INACTIVE") {
      throw new ForbiddenError(
        "An active renter membership is required to view owner contact details.",
      );
    }

    const owner = await firestore.getDocument(`users/${ownerId}`);
    if (!owner || !isOwnerProfile(owner)) {
      throw new NotFoundError("Owner not found.");
    }

    const phone = typeof owner.phone === "string" ? owner.phone.trim() : "";
    const ownerName = typeof owner.fullName === "string" ? owner.fullName : "";
    return jsonResponse(
      successEnvelope({
        ownerId,
        ownerName,
        phone: phone.length > 0 ? phone : null,
      }),
    );
  } catch (error) {
    return errorResponse(error);
  }
}
