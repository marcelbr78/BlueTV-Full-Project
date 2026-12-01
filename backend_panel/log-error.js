const knownCodes = new Set([
  'ECONNREFUSED', 'ECONNRESET', 'ENOTFOUND', 'EAI_AGAIN', 'ETIMEDOUT',
  'ERR_INVALID_URL', 'CERT_HAS_EXPIRED',
  'SQLITE_BUSY', 'SQLITE_CONSTRAINT', 'SQLITE_CONSTRAINT_UNIQUE', 'SQLITE_READONLY', 'SQLITE_FULL'
]);

const knownNames = new Set([
  'AbortError', 'TimeoutError', 'TypeError', 'SyntaxError', 'RangeError', 'LibsqlError'
]);

// Only log values we define. Messages and stacks can contain provider URLs, SQL values or tokens.
module.exports = function errorLabel(error) {
  if (knownCodes.has(error?.code)) return error.code;
  return knownNames.has(error?.name) ? error.name : 'Error';
};
