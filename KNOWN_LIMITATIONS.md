# RentEasy — Known Limitations & Fallback Behavior

This document outlines known architectural limitations, third-party service dependencies, and fail-closed fallback behaviors in the RentEasy Android application.

---

## 1. Cloud & Serverless Infrastructure
*   **Firebase Spark Plan Limits:** RentEasy is designed around a zero-cost serverless model. Because Firebase Spark does not support cloud functions with outbound HTTP networking, all server-side operations (payment verification webhooks, admin decisions, FCM notification triggers) are offloaded to an external **Cloudflare Worker**.
*   **Cloudflare Worker Free Tier Constraints:** Cloudflare Workers Free enforces a 10ms CPU limit per request and cold start latencies. The app caches Google Auth tokens and manages connection retries to accommodate these limits.

## 2. Offline & Caching Scope
*   **Selective Caching:** To ensure data privacy and freshness, Room offline caching is restricted to **public properties and user favourites**. Sensitive transactional and administrative data—including `bookings`, `payments`, and `verifications`—are **never** cached on disk in Room.
*   **Network-Required Flows:** Actions such as identity verification uploads, payment checkouts, chat sending, and admin approvals require an active network connection and will fail gracefully with an offline error banner when disconnected.

## 3. Worker & Payment Gateway (Chapa) Outage Fallbacks
*   **Fail-Closed Payment Architecture:** If the Cloudflare Worker or Chapa payment gateway is unreachable during checkout, the app fails closed. Bookings remain in an unpaid/pending state (`paymentStatus = UNPAID`), preventing any client-side false payment success or self-approval.
*   **Admin Verification Resiliency:** If admin decision endpoints are unavailable, submission states remain under review (`PENDING_REVIEW`) until connectivity is restored and admin review is completed through the Worker.
