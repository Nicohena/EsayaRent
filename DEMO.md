# RentEasy — Jury Demonstration Script (`DEMO.md`)

This document outlines the step-by-step demonstration script for the RentEasy project presentation and jury review.

---

## 1. Test Accounts & Provisioning

> [!IMPORTANT]
> **Security Rule:** Never hardcode passwords or credentials in source control. Test accounts must be provisioned securely via the Firebase Console or local provisioning scripts.

To run the demonstration, ensure you have provisioned the following roles in your Firebase project:
1. **Renter Account:** Standard user account (Email verified, `verificationLevel = BASIC` or `ID_VERIFIED`).
2. **Owner Account:** User account with `isOwner = true` and submitted identity/ownership documents.
3. **Admin Account:** User account provisioned with the Firebase Auth custom claim `admin: true` (using Firebase Admin SDK or local admin script).

---

## 2. Step-by-Step Jury Demonstration Script

| Step | Feature / Flow | Actions to Perform | Expected Results |
|:---|:---|:---|:---|
| **1** | **Authentication & Email Gate** | 1. Launch app to Splash / Welcome screen.<br>2. Attempt sign-in with an unverified email.<br>3. Sign in with a verified test account. | Unverified accounts are signed out immediately with an email-verification prompt. Verified accounts route successfully to Home or Owner Dashboard. |
| **2** | **Discovery & OSMDroid Map** | 1. Browse the Home feed categories and search districts (e.g., Bole).<br>2. Tap the Map icon to open the interactive OSMDroid map. | Properties load instantly with local Room caching. OSMDroid map renders markers smoothly with district-level clustering. |
| **3** | **Identity Verification** | 1. Navigate to Profile → Identity Verification.<br>2. Upload ID front/back, liveness selfie, and ownership proof.<br>3. Submit for review. | Documents upload securely to private Firebase Storage paths. Verification status transitions to `PENDING_REVIEW` with timeline progress shown. |
| **4** | **Owner Listing & Moderation** | 1. Log in as an Owner.<br>2. Tap 'Add New Property', enter details, and select location coordinates.<br>3. Submit listing. | Property is created in Firestore with status `PENDING`, awaiting admin moderation before appearing publicly. |
| **5** | **Secure Checkout / Payment** | 1. As a verified Renter, select a property and tap 'Book Now'.<br>2. Proceed to checkout.<br>3. Initiate payment. | Worker-backed payment intent is created securely. Checkout fails closed if network or Worker is unreachable. No mock success without server confirmation. |
| **6** | **Real-Time Chat & Push (FCM)** | 1. Tap 'Message Owner' on a listing.<br>2. Send a real-time message.<br>3. Verify FCM notification channels (`chat`, `bookings`). | Messages persist in Firestore with server timestamps (`FieldValue.serverTimestamp()`). Incoming messages trigger system notifications with deep links. |
| **7** | **Admin Moderation & Audit** | 1. Log in as an Admin.<br>2. Open Profile → Admin Control Panel.<br>3. Review pending verification docs using the secure viewer (`FLAG_SECURE`).<br>4. Approve/reject with reason.<br>5. Check Audit History. | Non-admins cannot access admin routes. Admins can approve/reject verifications and properties. Every decision creates an immutable entry in `admin_audit_logs`. |
