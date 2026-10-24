package org.calcount.gateway.barcode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BarcodeDetectorTest {

    @Test
    void acceptsTheStandardLengthsWithAValidCheckDigit() {
        assertThat(BarcodeDetector.isValid("4006381333931")).as("EAN-13").isTrue();
        assertThat(BarcodeDetector.isValid("012345678905")).as("UPC-A").isTrue();
        assertThat(BarcodeDetector.isValid("96385074")).as("EAN-8").isTrue();
        assertThat(BarcodeDetector.isValid("00012345678905")).as("GTIN-14").isTrue();
        assertThat(BarcodeDetector.isValid("8410000000009")).isTrue();
    }

    @Test
    void rejectsAWrongCheckDigitOrAnOddLength() {
        assertThat(BarcodeDetector.isValid("8410000000000")).as("wrong check digit").isFalse();
        assertThat(BarcodeDetector.isValid("4006381333932")).isFalse();
        assertThat(BarcodeDetector.isValid("96385075")).isFalse();
        assertThat(BarcodeDetector.isValid("123456789")).as("9 digits").isFalse();
        assertThat(BarcodeDetector.isValid("1234567890")).as("10 digits").isFalse();
        assertThat(BarcodeDetector.isValid("12345678901")).as("11 digits").isFalse();
        assertThat(BarcodeDetector.isValid("")).isFalse();
        assertThat(BarcodeDetector.isValid("84100000000a9")).isFalse();
    }

    @Test
    void aBarcodeAloneLeavesNoRest() {
        var found = BarcodeDetector.find("8410000000009").orElseThrow();

        assertThat(found.barcode()).isEqualTo("8410000000009");
        assertThat(found.rest()).isEmpty();
    }

    @Test
    void theRestIsEverythingElseInTheMessage() {
        assertThat(BarcodeDetector.find("8410000000009 150 g").orElseThrow().rest()).isEqualTo("150 g");
        assertThat(BarcodeDetector.find("150 g 8410000000009").orElseThrow().rest()).isEqualTo("150 g");
        assertThat(BarcodeDetector.find("  8410000000009  one   cup ").orElseThrow().rest()).isEqualTo("one cup");
        assertThat(BarcodeDetector.find("yogur 8410000000009, una taza").orElseThrow().rest())
                .isEqualTo("yogur , una taza");
    }

    @Test
    void textWithoutABarcodeIsNotOne() {
        assertThat(BarcodeDetector.find("steak angus 150g")).isEmpty();
        assertThat(BarcodeDetector.find("")).isEmpty();
        assertThat(BarcodeDetector.find(null)).isEmpty();
    }

    @Test
    void phoneNumbersAndDatesAreNotBarcodes() {
        assertThat(BarcodeDetector.find("llámame al 34600123456")).as("11 digits").isEmpty();
        assertThat(BarcodeDetector.find("20261024")).as("an 8-digit date fails the check digit").isEmpty();
        assertThat(BarcodeDetector.find("8410000000000")).as("a typo in the check digit").isEmpty();
    }

    @Test
    void aLongerNumberIsNotCutIntoABarcode() {
        // 15 digits: the 13 digits inside would be a valid EAN-13, but the number as a whole is not one.
        assertThat(BarcodeDetector.find("840006381333931")).isEmpty();
    }

    @Test
    void theFirstValidNumberWins() {
        var found = BarcodeDetector.find("8410000000000 and 4006381333931").orElseThrow();

        assertThat(found.barcode()).isEqualTo("4006381333931");
        assertThat(found.rest()).isEqualTo("8410000000000 and");
    }
}
