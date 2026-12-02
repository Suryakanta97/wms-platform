package com.wms.inbound.workflow.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Lottable15Attributes {

    private String lottable01;    // Primary Batch / Lot Number
    private String lottable02;    // Supplier / Mill / Dye Lot Number
    private String lottable03;    // Country of Origin (ISO-2/3)
    private LocalDate lottable04; // Manufacturing / Production Date
    private LocalDate lottable05; // Expiration Date (used for FEFO)
    private LocalDate lottable06; // Best-Before / QC Retest Date
    private String lottable07;    // Quality Grade / Shade / Purity Class
    private String lottable08;    // Container / Bill of Lading / Airway Bill Ref
    private String lottable09;    // Customs / Duty / Bonded Status
    private String lottable10;    // Storage Temperature / Handling Class
    private String lottable11;    // Heat / Coil / Master Serial Reference
    private String lottable12;    // Certificate of Analysis (COA) / Test Report No
    private String lottable13;    // Packaging / Artwork Revision Code
    private Double lottable14;    // Numeric Spec (e.g., Fabric GSM, Potency %, Moisture %)
    private String lottable15;    // Storer-Specific Custom Tag

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("lottable01", lottable01);
        map.put("lottable02", lottable02);
        map.put("lottable03", lottable03);
        map.put("lottable04", lottable04 != null ? lottable04.toString() : null);
        map.put("lottable05", lottable05 != null ? lottable05.toString() : null);
        map.put("lottable06", lottable06 != null ? lottable06.toString() : null);
        map.put("lottable07", lottable07);
        map.put("lottable08", lottable08);
        map.put("lottable09", lottable09);
        map.put("lottable10", lottable10);
        map.put("lottable11", lottable11);
        map.put("lottable12", lottable12);
        map.put("lottable13", lottable13);
        map.put("lottable14", lottable14);
        map.put("lottable15", lottable15);
        return map;
    }
}