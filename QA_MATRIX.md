# RentEasy — Manual QA Matrix

This document provides the complete manual QA matrix for the RentEasy Android application. It covers scenarios that require device-level or network-level verification.

> [!NOTE]
> **Execution Status:** Build compilation (`assembleDebug`) is verified and passing. Runtime scenarios below require physical device or emulator execution and are marked as *Pending Physical Testing* until executed.

---

## QA Test Scenarios

| ID | Scenario | Test Steps | Expected Results | Status | Evidence | Tester & Date |
|:---|:---|:---|:---|:---|:---|:---|
| **QA-01** | **Screen Rotation** | 1. Open Map or Property Detail screen.<br>2. Rotate device between portrait and landscape.<br>3. Verify state retention. | UI gracefully reflows without loss of scroll position, map zoom, or input text. ViewModel state is preserved across configuration changes. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-02** | **App Killed During Checkout** | 1. Initiate a property booking and proceed to checkout.<br>2. Select payment method and trigger payment.<br>3. Force-kill the app mid-transaction.<br>4. Re-open app and check bookings. | The booking remains in `PENDING` or `UNPAID` (fail-closed payment design). No false paid status is recorded. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-03** | **Offline Behavior** | 1. Disable Wi-Fi and mobile data.<br>2. Open app, browse cached properties and favourites.<br>3. Attempt to submit a new booking or chat message. | Cached properties and favourites load from Room. Actions requiring network (checkout, chat send, verification upload) display an offline error banner and fail gracefully. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-04** | **Slow Network** | 1. Throttle network using Network Profiler (e.g., 2G / High Latency).<br>2. Load property images or submit a review.<br>3. Observe loading indicators and timeouts. | Loading spinners / shimmer placeholders appear correctly. Operations timeout gracefully without ANRs or UI freezes. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-05** | **Low-End Device** | 1. Run app on a constrained emulator / low-RAM device.<br>2. Scroll rapidly through property image lists and map markers.<br>3. Monitor memory consumption. | Coil image loader memory caching (25%) and downsampling prevent OutOfMemory errors and jagged frame drops. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-06** | **Permission Denied** | 1. Trigger location permission or camera / notification permission prompt.<br>2. Deny permission.<br>3. Attempt actions requiring the permission. | App handles denial gracefully without crashing, offering rationale dialogs or fallback flows (e.g., manual district selection without GPS). | Pending Physical Testing | — | Unassigned / TBD |
| **QA-07** | **Admin Flows** | 1. Log in with an admin account (`admin: true` custom claim).<br>2. Open Profile → Admin Control Panel.<br>3. Review pending verifications and properties.<br>4. Approve/reject with a reason. | Non-admin users are blocked by security rules and route guards. Admins can view pending submissions, view documents securely (`FLAG_SECURE`), and submit decisions. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-08** | **Duplicate Review** | 1. Submit a review for a completed booking.<br>2. Attempt to submit a second review for the same booking. | System prevents duplicate review submissions or upserts correctly based on booking/user composite constraints. | Pending Physical Testing | — | Unassigned / TBD |
| **QA-09** | **Map Without Coordinates** | 1. Load a property listing lacking latitude/longitude coordinates.<br>2. Open Map or Property Detail. | App falls back gracefully to district centroid coordinates or displays a placeholder message without crashing. | Pending Physical Testing | — | Unassigned / TBD |
