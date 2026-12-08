/** GS1 check digit for the given digits (without the check digit). */
export function gs1CheckDigit(body: string): number {
  let sum = 0;
  for (let i = 0; i < body.length; i++) {
    const digit = Number(body[body.length - 1 - i]);
    sum += i % 2 === 0 ? digit * 3 : digit;
  }
  return (10 - (sum % 10)) % 10;
}

/** Mirrors the backend EanValidator: GTIN-8, -12 (UPC-A), -13 or -14 digits with a valid GS1 check digit. */
export function isValidEan(ean: string): boolean {
  if (!/^(\d{8}|\d{12,14})$/.test(ean)) return false;
  return gs1CheckDigit(ean.slice(0, -1)) === Number(ean.slice(-1));
}

export const EAN_RULE_MESSAGE = 'EAN must be 8, 12, 13 or 14 digits with a valid check digit';
