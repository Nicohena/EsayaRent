# RentEasy — Two-Rehearsal Operational Checklist

This document provides a two-rehearsal operational checklist for preparing the RentEasy application for jury demonstration and evaluation.

---

## Rehearsal 1: Technical & Environment Smoke Test

*Goal:* Verify that the build environment, Firebase configuration, dependencies, and local device/emulator setups are fully functional.

- [ ] **1.1 Environment Check:**
  - Android Studio Koala/Jellyfish and JDK 17 verified.
  - Gradle sync completes without errors.
- [ ] **1.2 Compilation Test:**
  - Run `./gradlew clean assembleDebug` — ensure build succeeds (`BUILD SUCCESSFUL`).
- [ ] **1.3 Firebase & Google Services:**
  - `google-services.json` present in `app/`.
  - Firebase Authentication and Firestore connectivity verified.
- [ ] **1.4 Device / Emulator Setup:**
  - Emulator or physical test device running Android 13+ (to test notification permissions).
  - OSMDroid map tiles loading correctly over network.
- [ ] **1.5 Notification Channels:**
  - Verify app startup successfully creates notification channels (`chat`, `bookings`, `verification`, `price_alerts`).

---

## Rehearsal 2: Full End-to-End Jury Dry Run

*Goal:* Practice the live jury demonstration following `DEMO.md` from start to finish, timing each step and verifying smooth transitions.

- [ ] **2.1 Authentication & Onboarding (2 mins):**
  - Launch app, show Welcome screen, sign in with verified renter account.
- [ ] **2.2 Discovery & OSMDroid Map (3 mins):**
  - Browse home feed, search by district, open interactive OSMDroid map and select property pins.
- [ ] **2.3 Identity Verification (3 mins):**
  - Navigate to Profile → Identity Verification, upload documents and liveness selfie, submit for review.
- [ ] **2.4 Owner Moderation & Checkout (4 mins):**
  - Switch to Owner account, add listing with coordinates.
  - Switch back to Renter account, initiate booking and secure checkout.
- [ ] **2.5 Chat & Push Notifications (3 mins):**
  - Open in-app chat, send real-time message via `ChatRepository`.
  - Verify FCM notification delivery and deep link navigation.
- [ ] **2.6 Admin Control Panel & Audit Log (3 mins):**
  - Log in with Admin account (`admin: true`), review verification docs in secure viewer (`FLAG_SECURE`), approve/reject with reason, and check audit history log.
- [ ] **2.7 Q&A & Wrap-up (5 mins):**
  - Address jury questions regarding security, fail-closed payments, and Cloudflare Worker architecture.
