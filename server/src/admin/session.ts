import { errorResponse, jsonResponse, successEnvelope } from "../errors";
import type { AuthContext } from "../types";
import { requireAdmin } from "./common";

export interface AdminSessionData {
  uid: string;
  email: string | null;
  admin: true;
}

/**
 * GET /admin/session — verifies that the signed-in Firebase account carries the
 * server-issued `admin` custom claim. The admin page calls this before showing
 * the dashboard so regular user accounts cannot enter the console at all.
 */
export async function handleAdminSession(auth: AuthContext): Promise<Response> {
  try {
    requireAdmin(auth);
    const data: AdminSessionData = {
      uid: auth.uid,
      email: auth.email ?? null,
      admin: true,
    };
    return jsonResponse(successEnvelope(data));
  } catch (error) {
    return errorResponse(error);
  }
}
