package com.catalog.product.domain;

/** GS1 identifiers: EAN-8, UPC-A (12), EAN-13 and GTIN-14, digits only, with a valid check digit. */
public final class EanValidator {

    private EanValidator() {
    }

    public static boolean isValid(String ean) {
        if (ean == null) {
            return false;
        }
        int length = ean.length();
        if (length != 8 && length != 12 && length != 13 && length != 14) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (ean.charAt(i) < '0' || ean.charAt(i) > '9') {
                return false;
            }
        }
        return checkDigit(ean.substring(0, length - 1)) == ean.charAt(length - 1) - '0';
    }

    /** Check digit for the given payload (all digits except the check digit). */
    public static int checkDigit(String payload) {
        int sum = 0;
        boolean weightThree = true;
        for (int i = payload.length() - 1; i >= 0; i--) {
            int digit = payload.charAt(i) - '0';
            sum += weightThree ? digit * 3 : digit;
            weightThree = !weightThree;
        }
        return (10 - sum % 10) % 10;
    }
}
