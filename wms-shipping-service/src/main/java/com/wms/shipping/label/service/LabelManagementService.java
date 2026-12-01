package com.wms.shipping.label.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.label.dto.GenerateCartonOrShippingLabelRequest;
import com.wms.shipping.label.dto.GeneratePalletLabelRequest;
import com.wms.shipping.label.dto.PrintActionRequest;
import com.wms.shipping.label.model.LabelTemplate;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.repository.LabelTemplateRepository;
import com.wms.shipping.label.repository.ShippingLabelRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LabelManagementService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";

    private final LabelTemplateRepository templateRepository;
    private final ShippingLabelRepository labelRepository;
    private final OutboxPublisher outboxPublisher;

    // --- Template Administration ---

    @Transactional
    public LabelTemplate saveTemplate(LabelTemplate template) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        templateRepository.findByTenantIdAndWarehouseIdAndTemplateCode(
                        tenantId, warehouseId, template.getTemplateCode())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Label template already exists: " + template.getTemplateCode());
                });

        template.setTenantId(tenantId);
        template.setWarehouseId(warehouseId);
        template.setLabelType(template.getLabelType().trim().toUpperCase());
        if (template.getFormatLanguage() == null || template.getFormatLanguage().isBlank()) {
            template.setFormatLanguage("ZPL");
        }
        return templateRepository.save(template);
    }

    public List<LabelTemplate> listTemplates(String labelType) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (labelType != null && !labelType.isBlank()) {
            return templateRepository.findByTenantIdAndWarehouseIdAndLabelTypeAndActiveTrue(
                    tenantId, warehouseId, labelType.trim().toUpperCase());
        }
        return templateRepository.findByTenantIdAndWarehouseIdAndActiveTrue(tenantId, warehouseId);
    }

    // --- Carton & Shipping Label Generation ---

    @Transactional
    public ShippingLabel generateCartonOrShippingLabel(GenerateCartonOrShippingLabelRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String labelType = (req.getLabelType() != null && !req.getLabelType().isBlank())
                ? req.getLabelType().trim().toUpperCase()
                : "SHIPPING_LABEL";

        if (!"CARTON_LABEL".equals(labelType) && !"SHIPPING_LABEL".equals(labelType)) {
            throw new IllegalArgumentException("labelType must be CARTON_LABEL or SHIPPING_LABEL");
        }

        LabelTemplate template = resolveBestTemplate(
                tenantId, warehouseId, labelType, req.getTemplateCode(),
                req.getOwnerCustomerCode(), req.getCarrierCode());

        String sscc18 = (req.getSscc18Barcode() != null && !req.getSscc18Barcode().isBlank())
                ? req.getSscc18Barcode().trim()
                : generateSscc18();

        String trackingNo = req.getTrackingNumber();
        if ("SHIPPING_LABEL".equals(labelType) && (trackingNo == null || trackingNo.isBlank())) {
            String carrierPrefix = (req.getCarrierCode() != null && !req.getCarrierCode().isBlank())
                    ? req.getCarrierCode().replaceAll("[^A-Za-z0-9]", "").toUpperCase()
                    : "AWB";
            trackingNo = carrierPrefix + "-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();
        }

        String primaryBarcode = "SHIPPING_LABEL".equals(labelType) && trackingNo != null
                ? trackingNo
                : sscc18;

        String boxSeqDisplay = (req.getCartonSequence() != null && req.getTotalCartonsInOrder() != null)
                ? req.getCartonSequence() + " of " + req.getTotalCartonsInOrder()
                : (req.getCartonSequence() != null ? String.valueOf(req.getCartonSequence()) : "1 of 1");

        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("tenantId", tenantId);
        variables.put("warehouseId", warehouseId);
        variables.put("labelType", labelType);
        variables.put("orderNumber", safeStr(req.getOrderNumber(), "N/A"));
        variables.put("waveNumber", safeStr(req.getWaveNumber(), "N/A"));
        variables.put("customerCode", safeStr(req.getCustomerCode(), "N/A"));
        variables.put("customerName", safeStr(req.getCustomerName(), safeStr(req.getCustomerCode(), "VALUED CUSTOMER")));
        variables.put("cartonLpn", req.getCartonLpn().trim());
        variables.put("sscc18Barcode", sscc18);
        variables.put("trackingNumber", safeStr(trackingNo, sscc18));
        variables.put("barcodeValue", primaryBarcode);
        variables.put("carrierCode", safeStr(req.getCarrierCode(), "STANDARD_CARRIER"));
        variables.put("shippingServiceLevel", safeStr(req.getShippingServiceLevel(), "STANDARD"));
        variables.put("routeCode", safeStr(req.getRouteCode(), "GENERAL_ROUTE"));
        variables.put("stagingDockCode", safeStr(req.getStagingDockCode(), "STAGE-OUT-01"));
        variables.put("destinationCity", safeStr(req.getDestinationCity(), ""));
        variables.put("destinationPostalCode", safeStr(req.getDestinationPostalCode(), ""));
        variables.put("sealNumber", safeStr(req.getSealNumber(), "UNSEALED"));
        variables.put("boxSequence", boxSeqDisplay);
        variables.put("grossWeightKg", req.getGrossWeightKg() != null ? String.format("%.2f", req.getGrossWeightKg()) : "0.00");

        if (req.getExtraVariables() != null) {
            variables.putAll(req.getExtraVariables());
        }

        String renderedPayload = renderTemplateContent(template.getTemplateContent(), variables);
        String printerId = (req.getTargetPrinterId() != null && !req.getTargetPrinterId().isBlank())
                ? req.getTargetPrinterId().trim()
                : "ZEBRA-PACK-01";

        ShippingLabel label = new ShippingLabel();
        label.setTenantId(tenantId);
        label.setWarehouseId(warehouseId);
        label.setLabelNumber("LBL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        label.setLabelType(labelType);
        label.setTemplateCode(template.getTemplateCode());
        label.setFormatLanguage(template.getFormatLanguage());
        label.setOrderNumber(req.getOrderNumber());
        label.setWaveNumber(req.getWaveNumber());
        label.setPackSessionNumber(req.getPackSessionNumber());
        label.setCustomerCode(req.getCustomerCode());
        label.setOwnerCustomerCode(req.getOwnerCustomerCode());
        label.setTargetLpn(req.getCartonLpn().trim());
        label.setSscc18Barcode(sscc18);
        label.setTrackingNumber(trackingNo);
        label.setBarcodeValue(primaryBarcode);
        label.setCarrierCode(req.getCarrierCode());
        label.setShippingServiceLevel(req.getShippingServiceLevel());
        label.setRouteCode(req.getRouteCode());
        label.setStagingDockCode(req.getStagingDockCode());
        label.setSealNumber(req.getSealNumber());
        label.setBoxSequenceDisplay(boxSeqDisplay);
        label.setGrossWeightKg(req.getGrossWeightKg());
        label.setRenderedPayload(renderedPayload);
        label.setTargetPrinterId(printerId);
        label.setPrintCount(0);
        label.setStatus(req.isAutoQueuePrint() ? "QUEUED_FOR_PRINT" : "GENERATED");
        label.setTemplateVariables(variables);

        ShippingLabel saved = labelRepository.save(label);

        outboxPublisher.recordEvent(
                tenantId,
                "ShippingLabel",
                saved.getId(),
                "LABEL_GENERATED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("labelNumber", saved.getLabelNumber()),
                        Map.entry("labelType", saved.getLabelType()),
                        Map.entry("orderNumber", safeStr(saved.getOrderNumber(), "")),
                        Map.entry("targetLpn", saved.getTargetLpn()),
                        Map.entry("sscc18Barcode", saved.getSscc18Barcode()),
                        Map.entry("trackingNumber", safeStr(saved.getTrackingNumber(), "")),
                        Map.entry("targetPrinterId", saved.getTargetPrinterId()),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    // --- Master Pallet Label Generation ---

    @Transactional
    public ShippingLabel generatePalletLabel(GeneratePalletLabelRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        LabelTemplate template = resolveBestTemplate(
                tenantId, warehouseId, "PALLET_LABEL", req.getTemplateCode(),
                req.getOwnerCustomerCode(), req.getCarrierCode());

        String palletLpn = (req.getPalletLpn() != null && !req.getPalletLpn().isBlank())
                ? req.getPalletLpn().trim()
                : "PLT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String sscc18 = generateSscc18();

        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("tenantId", tenantId);
        variables.put("warehouseId", warehouseId);
        variables.put("labelType", "PALLET_LABEL");
        variables.put("palletLpn", palletLpn);
        variables.put("cartonLpn", palletLpn);
        variables.put("sscc18Barcode", sscc18);
        variables.put("barcodeValue", sscc18);
        variables.put("orderNumber", safeStr(req.getOrderNumber(), "MULTI_ORDER_PALLET"));
        variables.put("waveNumber", safeStr(req.getWaveNumber(), "N/A"));
        variables.put("customerCode", safeStr(req.getCustomerCode(), "N/A"));
        variables.put("customerName", safeStr(req.getCustomerName(), safeStr(req.getCustomerCode(), "CONSOLIDATED")));
        variables.put("carrierCode", safeStr(req.getCarrierCode(), "STANDARD_CARRIER"));
        variables.put("routeCode", safeStr(req.getRouteCode(), "GENERAL_ROUTE"));
        variables.put("stagingDockCode", safeStr(req.getStagingDockCode(), "STAGE-OUT-01"));
        variables.put("cartonCount", String.valueOf(req.getChildCartonLpns().size()));
        variables.put("grossWeightKg", req.getTotalPalletGrossWeightKg() != null
                ? String.format("%.2f", req.getTotalPalletGrossWeightKg())
                : "0.00");

        if (req.getExtraVariables() != null) {
            variables.putAll(req.getExtraVariables());
        }

        String renderedPayload = renderTemplateContent(template.getTemplateContent(), variables);
        String printerId = (req.getTargetPrinterId() != null && !req.getTargetPrinterId().isBlank())
                ? req.getTargetPrinterId().trim()
                : "ZEBRA-DOCK-01";

        ShippingLabel label = new ShippingLabel();
        label.setTenantId(tenantId);
        label.setWarehouseId(warehouseId);
        label.setLabelNumber("LBL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        label.setLabelType("PALLET_LABEL");
        label.setTemplateCode(template.getTemplateCode());
        label.setFormatLanguage(template.getFormatLanguage());
        label.setOrderNumber(req.getOrderNumber());
        label.setWaveNumber(req.getWaveNumber());
        label.setCustomerCode(req.getCustomerCode());
        label.setOwnerCustomerCode(req.getOwnerCustomerCode());
        label.setTargetLpn(palletLpn);
        label.setSscc18Barcode(sscc18);
        label.setBarcodeValue(sscc18);
        label.setChildCartonLpns(List.copyOf(req.getChildCartonLpns()));
        label.setCarrierCode(req.getCarrierCode());
        label.setRouteCode(req.getRouteCode());
        label.setStagingDockCode(req.getStagingDockCode());
        label.setBoxSequenceDisplay(req.getChildCartonLpns().size() + " Carton(s)");
        label.setGrossWeightKg(req.getTotalPalletGrossWeightKg());
        label.setRenderedPayload(renderedPayload);
        label.setTargetPrinterId(printerId);
        label.setPrintCount(0);
        label.setStatus(req.isAutoQueuePrint() ? "QUEUED_FOR_PRINT" : "GENERATED");
        label.setTemplateVariables(variables);

        ShippingLabel saved = labelRepository.save(label);

        outboxPublisher.recordEvent(
                tenantId,
                "ShippingLabel",
                saved.getId(),
                "PALLET_LABEL_GENERATED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("labelNumber", saved.getLabelNumber()),
                        Map.entry("palletLpn", saved.getTargetLpn()),
                        Map.entry("sscc18Barcode", saved.getSscc18Barcode()),
                        Map.entry("childCartonCount", saved.getChildCartonLpns().size()),
                        Map.entry("stagingDockCode", safeStr(saved.getStagingDockCode(), "STAGE-OUT-01"))
                )
        );
        return saved;
    }

    // --- Printer Confirmation, Reprint & Void ---

    @Transactional
    public ShippingLabel confirmPrinted(String labelNumber, PrintActionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShippingLabel label = getByLabelNumber(labelNumber);
        if ("VOIDED".equals(label.getStatus())) {
            throw new IllegalStateException("Cannot print a VOIDED label: " + labelNumber);
        }

        Instant now = Instant.now();
        int currentPrints = label.getPrintCount() != null ? label.getPrintCount() : 0;
        if (currentPrints == 0) {
            label.setFirstPrintedAt(now);
        }
        label.setPrintCount(currentPrints + 1);
        label.setLastPrintedAt(now);
        label.setLastPrintedByOperatorId(req != null && req.getOperatorId() != null ? req.getOperatorId() : "PRINTER_AGENT");
        if (req != null && req.getTargetPrinterId() != null && !req.getTargetPrinterId().isBlank()) {
            label.setTargetPrinterId(req.getTargetPrinterId().trim());
        }
        label.setStatus("PRINTED");

        ShippingLabel saved = labelRepository.save(label);

        outboxPublisher.recordEvent(
                tenantId,
                "ShippingLabel",
                saved.getId(),
                "LABEL_PRINTED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("labelNumber", saved.getLabelNumber()),
                        Map.entry("targetLpn", saved.getTargetLpn()),
                        Map.entry("printCount", saved.getPrintCount()),
                        Map.entry("targetPrinterId", saved.getTargetPrinterId())
                )
        );
        return saved;
    }

    @Transactional
    public ShippingLabel requestReprint(String labelNumber, PrintActionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShippingLabel label = getByLabelNumber(labelNumber);
        if ("VOIDED".equals(label.getStatus())) {
            throw new IllegalStateException("Cannot reprint a VOIDED label: " + labelNumber);
        }

        if (req != null && req.getTargetPrinterId() != null && !req.getTargetPrinterId().isBlank()) {
            label.setTargetPrinterId(req.getTargetPrinterId().trim());
        }
        label.setLastPrintedByOperatorId(req != null && req.getOperatorId() != null ? req.getOperatorId() : "OP_REPRINT");
        label.setStatus("QUEUED_FOR_PRINT");

        ShippingLabel saved = labelRepository.save(label);

        outboxPublisher.recordEvent(
                tenantId,
                "ShippingLabel",
                saved.getId(),
                "LABEL_REPRINTED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("labelNumber", saved.getLabelNumber()),
                        Map.entry("targetLpn", saved.getTargetLpn()),
                        Map.entry("targetPrinterId", saved.getTargetPrinterId()),
                        Map.entry("reason", req != null && req.getReason() != null ? req.getReason() : "Operator reprint")
                )
        );
        return saved;
    }

    @Transactional
    public ShippingLabel voidLabel(String labelNumber, String reason) {
        ShippingLabel label = getByLabelNumber(labelNumber);
        label.setStatus("VOIDED");
        label.setVoidReason(reason != null && !reason.isBlank() ? reason : "Voided by operator");
        return labelRepository.save(label);
    }

    public ShippingLabel getByLabelNumber(String labelNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return labelRepository.findByTenantIdAndWarehouseIdAndLabelNumber(tenantId, warehouseId, labelNumber)
                .orElseThrow(() -> new IllegalArgumentException("Shipping label not found: " + labelNumber));
    }

    public List<ShippingLabel> listLabels(String orderNumber, String targetLpn, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (orderNumber != null && !orderNumber.isBlank()) {
            return labelRepository.findByTenantIdAndWarehouseIdAndOrderNumber(tenantId, warehouseId, orderNumber);
        }
        if (targetLpn != null && !targetLpn.isBlank()) {
            return labelRepository.findByTenantIdAndWarehouseIdAndTargetLpn(tenantId, warehouseId, targetLpn);
        }
        if (status != null && !status.isBlank()) {
            return labelRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return labelRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Template Resolution & ZPL II Rendering ---

    private LabelTemplate resolveBestTemplate(
            String tenantId, String warehouseId, String labelType,
            String explicitTemplateCode, String ownerCustomerCode, String carrierCode) {

        if (explicitTemplateCode != null && !explicitTemplateCode.isBlank()) {
            return templateRepository.findByTenantIdAndWarehouseIdAndTemplateCode(
                            tenantId, warehouseId, explicitTemplateCode.trim())
                    .orElseThrow(() -> new IllegalArgumentException("Label template not found: " + explicitTemplateCode));
        }

        List<LabelTemplate> candidates = templateRepository
                .findByTenantIdAndWarehouseIdAndLabelTypeAndActiveTrue(tenantId, warehouseId, labelType);

        Optional<LabelTemplate> bestMatch = candidates.stream()
                .filter(t -> ownerCustomerCode == null || ownerCustomerCode.isBlank()
                        || t.getOwnerCustomerCode() == null || t.getOwnerCustomerCode().isBlank()
                        || ownerCustomerCode.equalsIgnoreCase(t.getOwnerCustomerCode()))
                .filter(t -> carrierCode == null || carrierCode.isBlank()
                        || t.getCarrierCode() == null || t.getCarrierCode().isBlank()
                        || carrierCode.equalsIgnoreCase(t.getCarrierCode()))
                .max(Comparator.comparingInt(t -> scoreTemplateSpecificity(t, ownerCustomerCode, carrierCode)));

        return bestMatch.orElseGet(() -> buildBuiltInZplTemplate(labelType));
    }

    private int scoreTemplateSpecificity(LabelTemplate t, String ownerCustomerCode, String carrierCode) {
        int score = t.isDefaultForType() ? 1 : 0;
        if (ownerCustomerCode != null && ownerCustomerCode.equalsIgnoreCase(t.getOwnerCustomerCode())) {
            score += 10;
        }
        if (carrierCode != null && carrierCode.equalsIgnoreCase(t.getCarrierCode())) {
            score += 5;
        }
        return score;
    }

    private LabelTemplate buildBuiltInZplTemplate(String labelType) {
        LabelTemplate fallback = new LabelTemplate();
        fallback.setTemplateCode("BUILTIN_" + labelType + "_4X6");
        fallback.setLabelType(labelType);
        fallback.setFormatLanguage("ZPL");

        if ("PALLET_LABEL".equals(labelType)) {
            fallback.setTemplateContent("""
                    ^XA
                    ^FO40,40^A0N,42,42^FDMASTER PALLET MANIFEST^FS
                    ^FO40,95^A0N,28,28^FDTenant: {{tenantId}} | WH: {{warehouseId}}^FS
                    ^FO40,135^A0N,28,28^FDCustomer: {{customerName}}^FS
                    ^FO40,175^A0N,28,28^FDCarrier: {{carrierCode}} | Route: {{routeCode}}^FS
                    ^FO40,215^A0N,28,28^FDStaging Dock: {{stagingDockCode}} | Cartons: {{cartonCount}}^FS
                    ^FO40,255^A0N,28,28^FDGross Weight: {{grossWeightKg}} KG^FS
                    ^FO40,320^BY3^BCN,130,Y,N,N^FD{{sscc18Barcode}}^FS
                    ^FO40,500^A0N,30,30^FDPallet LPN: {{palletLpn}}^FS
                    ^XZ
                    """);
        } else {
            fallback.setTemplateContent("""
                    ^XA
                    ^FO40,40^A0N,40,40^FD{{carrierCode}} - {{shippingServiceLevel}}^FS
                    ^FO40,90^A0N,26,26^FDOrder: {{orderNumber}} | Box: {{boxSequence}}^FS
                    ^FO40,125^A0N,26,26^FDTo: {{customerName}} ({{destinationCity}} {{destinationPostalCode}})^FS
                    ^FO40,160^A0N,26,26^FDRoute: {{routeCode}} | Dock: {{stagingDockCode}}^FS
                    ^FO40,195^A0N,26,26^FDWeight: {{grossWeightKg}} KG | Seal: {{sealNumber}}^FS
                    ^FO40,255^BY3^BCN,120,Y,N,N^FD{{barcodeValue}}^FS
                    ^FO40,430^A0N,28,28^FDCarton LPN: {{cartonLpn}}^FS
                    ^FO40,470^A0N,24,24^FDSSCC-18: {{sscc18Barcode}}^FS
                    ^XZ
                    """);
        }
        return fallback;
    }

    private String renderTemplateContent(String rawTemplate, Map<String, Object> variables) {
        String rendered = rawTemplate;
        for (Map.Entry<String, Object> entry : variables.entrySet()) {
            String placeholder = "{{" + entry.getKey() + "}}";
            rendered = rendered.replace(placeholder, String.valueOf(entry.getValue()));
        }
        return rendered;
    }

    private String generateSscc18() {
        long randomDigits = Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100_000_000_000_000L;
        return String.format("001890123%011d", randomDigits).substring(0, 18);
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}