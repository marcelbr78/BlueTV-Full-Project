const crypto = require('crypto');

const MIN_SECRET_BYTES = 32;

function requireWebhookSecret(environmentVariable) {
  return function authenticateWebhook(req, res, next) {
    const expected = process.env[environmentVariable];
    if (typeof expected !== 'string' || Buffer.byteLength(expected.trim(), 'utf8') < MIN_SECRET_BYTES) {
      return res.status(503).json({ success: false, error: 'Webhook authentication is not configured' });
    }

    const authorization = req.get('authorization') || '';
    const bearer = /^Bearer\s+(.+)$/i.exec(authorization)?.[1];
    const supplied = req.get('x-webhook-secret') || bearer || '';
    const expectedBytes = Buffer.from(expected.trim(), 'utf8');
    const suppliedBytes = Buffer.from(supplied, 'utf8');
    const matches = suppliedBytes.length === expectedBytes.length
      && crypto.timingSafeEqual(suppliedBytes, expectedBytes);

    if (!matches) return res.status(401).json({ success: false, error: 'Unauthorized webhook' });
    return next();
  };
}

module.exports = { requireWebhookSecret };
