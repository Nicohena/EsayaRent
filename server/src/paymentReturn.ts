const SAFE_REF_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;

function extractTxRef(url: URL): string | undefined {
  const candidates = ["tx_ref", "trx_ref", "txRef", "merchant_reference"];
  for (const key of candidates) {
    const raw = (url.searchParams.get(key) ?? "").trim();
    if (SAFE_REF_PATTERN.test(raw)) return raw;
  }
  return undefined;
}

/**
 * GET /payments/return — public HTTPS landing page for Chapa hosted checkout.
 * Redirects the user back into the Android app via `renteasy://payment/return`,
 * with a manual button fallback if the browser blocks automatic app redirects.
 */
export async function handlePaymentReturn(request: Request): Promise<Response> {
  const txRef = extractTxRef(new URL(request.url));
  const deepLink = txRef
    ? `renteasy://payment/return?tx_ref=${encodeURIComponent(txRef)}`
    : "renteasy://payment/return";
  const escapedDeepLink = deepLink.replace(/"/g, "&quot;");
  const jsonDeepLink = JSON.stringify(deepLink);

  const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <meta name="robots" content="noindex,nofollow" />
  <meta http-equiv="refresh" content="0;url=${escapedDeepLink}" />
  <title>Returning to RentEasy…</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #0b1118; color: #edf3f8; margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 24px; text-align: center; }
    .card { background: #121c27; border: 1px solid #223244; border-radius: 16px; padding: 28px 24px; max-width: 380px; width: 100%; }
    h1 { margin: 0 0 8px; font-size: 20px; }
    p { margin: 0 0 20px; color: #9aabb9; font-size: 14px; line-height: 1.5; }
    a { display: inline-block; background: #39c67b; color: #072312; text-decoration: none; font-weight: 700; padding: 12px 20px; border-radius: 10px; font-size: 14px; }
  </style>
</head>
<body>
  <div class="card">
    <h1>Returning to RentEasy…</h1>
    <p>Payment received. If the app doesn't open automatically, tap the button below.</p>
    <a href="${escapedDeepLink}">Return to RentEasy</a>
  </div>
  <script>window.location.replace(${jsonDeepLink});</script>
</body>
</html>`;

  return new Response(html, {
    status: 200,
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      "referrer-policy": "no-referrer",
    },
  });
}
