import { gs1CheckDigit, isValidEan } from './ean';

describe('EAN validation', () => {
  it('accepts valid GS1 codes of 8, 13 and 14 digits, including leading zeros', () => {
    expect(isValidEan('9780140439076')).toBe(true);
    expect(isValidEan('96385074')).toBe(true);
    expect(isValidEan('00012345600012')).toBe(true);
    expect(isValidEan('0012345678905')).toBe(true);
  });

  it('rejects wrong check digits, wrong lengths and non-digits', () => {
    expect(isValidEan('9780140439077')).toBe(false);
    expect(isValidEan('1234567')).toBe(false);
    // 9–11 digits are not GTIN lengths, even with a matching check digit.
    expect(isValidEan('1234567895')).toBe(false);
    expect(isValidEan('123456789012345')).toBe(false);
    expect(isValidEan('97801404390a6')).toBe(false);
  });

  it('computes the check digit from the body', () => {
    expect(gs1CheckDigit('978014043907')).toBe(6);
  });
});
