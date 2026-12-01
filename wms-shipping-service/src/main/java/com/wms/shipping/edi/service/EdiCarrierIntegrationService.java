package com.wms.shipping.edi.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.dispatch.model.DispatchedOrderSummary;
import com.wms.shipping.dispatch.model.ShipmentDispatch;
import com.wms.shipping.dispatch.repository.ShipmentDispatchRepository;
import com.wms.shipping.edi.dto.CarrierTrackingWebhookRequest;
import com.wms.shipping.edi.dto.GenerateOutboundEdiRequest;
import com.wms.shipping.edi.dto.InboundEdi940Request;
import com.wms.shipping.edi.dto.InboundEdi940Request.Edi940Line;
import com.wms.shipping.edi.model.CarrierShipmentTracking;
import com.wms.shipping.edi.model.CarrierTrackingMilestone;
import com.wms.shipping.edi.model.EdiTransactionEnvelope;
import com.wms.shipping.edi.model.TradingPartnerCarrierProfile;
import com.wms.shipping.edi.repository.CarrierShipmentTrackingRepository;
import com.wms.shipping.edi.repository.EdiTransactionEnvelopeRepository;
import com.wms.shipping.edi.repository.TradingPartnerCarrierProfileRepository;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.repository.ShippingLabelRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class EdiCarrierIntegrationService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";
    private static final DateTimeFormatter X12_YYMMDD = DateTimeFormatter.ofPattern("yyMMdd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter X12_YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter X12_HHMM = DateTimeFormatter.ofPattern("HHmm").withZone(ZoneOffset.UTC);

    private final TradingPartnerCarrierProfileRepository partnerRepository;
    private final EdiTransactionEnvelopeRepository ediRepository;
    private final CarrierShipmentTrackingRepository trackingRepository;
    private final ShipmentDispatchRepository dispatchRepository;
    private final ShippingLabelRepository labelRepository;
    private final OutboxPublisher outboxPublisher;

    // --- Trading Partner & Carrier Profile Administration ---

    @Transactional
    public TradingPartnerCarrierProfile savePartnerProfile(TradingPartnerCarrierProfile profile) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String code = profile.getPartnerCode().trim().toUpperCase();
        partnerRepository.findByTenantIdAndWarehouseIdAndPartnerCode(tenantId, warehouseId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("EDI/Carrier partner profile already exists: " + code);
                });

        profile.setTenantId(tenantId);
        profile.setWarehouseId(warehouseId);
        profile.setPartnerCode(code);
        profile.setPartnerRole(profile.getPartnerRole().trim().toUpperCase());
        if (profile.getReceiverIsaId() == null || profile.getReceiverIsaId().isBlank()) {
            profile.setReceiverIsaId(code);
        }
        if (profile.getGsApplicationReceiverCode() == null || profile.getGsApplicationReceiverCode().isBlank()) {
            profile.setGsApplicationReceiverCode(code);
        }
        return partnerRepository.save(profile);
    }

    public List<TradingPartnerCarrierProfile> listPartnerProfiles() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return partnerRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Outbound EDI 856 (ASN) & EDI 945 (Warehouse Shipping Advice) ---

    @Transactional
    public List<EdiTransactionEnvelope> generateOutboundShippingEdi(GenerateOutboundEdiRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShipmentDispatch dispatch = dispatchRepository
                .findByTenantIdAndWarehouseIdAndShipmentNumber(tenantId, warehouseId, req.getShipmentNumber().trim())
                .orElseThrow(() -> new IllegalArgumentException(
                        "ShipmentDispatch not found: " + req.getShipmentNumber()));

        TradingPartnerCarrierProfile partner = resolvePartnerProfile(
                tenantId, warehouseId, req.getPartnerCode(), dispatch.getCarrierCode());

        // Gather all active labels (SSCC-18 and carrier AWB tracking numbers) for dispatched units
        List<ShippingLabel> unitLabels = new ArrayList<>();
        for (String lpn : dispatch.getDispatchedHandlingUnitLpns()) {
            labelRepository.findByTenantIdAndWarehouseIdAndTargetLpn(tenantId, warehouseId, lpn).stream()
                    .filter(l -> !"VOIDED".equals(l.getStatus()))
                    .findFirst()
                    .ifPresent(unitLabels::add);
        }

        // Initialize CarrierShipmentTracking records for every distinct AWB / tracking number
        initializeCarrierTrackingRecords(tenantId, warehouseId, dispatch, unitLabels);

        String requestedSet = (req.getTransactionSetCode() != null && !req.getTransactionSetCode().isBlank())
                ? req.getTransactionSetCode().trim().toUpperCase()
                : "ALL";

        List<EdiTransactionEnvelope> generated = new ArrayList<>();

        if ("856".equals(requestedSet) || "ALL".equals(requestedSet)) {
            generated.add(buildAndSaveEdi856Asn(tenantId, warehouseId, dispatch, partner, unitLabels));
        }
        if ("945".equals(requestedSet) || "ALL".equals(requestedSet)) {
            generated.add(buildAndSaveEdi945ShippingAdvice(tenantId, warehouseId, dispatch, partner, unitLabels));
        }

        if (generated.isEmpty()) {
            throw new IllegalArgumentException("transactionSetCode must be 856, 945, or ALL");
        }

        return generated;
    }

    // --- Inbound EDI 940 (Warehouse Shipping Order) & Auto EDI 997 ACK ---

    @Transactional
    public EdiTransactionEnvelope ingestInboundEdi940(InboundEdi940Request req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        TradingPartnerCarrierProfile partner = resolvePartnerProfile(
                tenantId, warehouseId, req.getPartnerCode(), null);

        Instant now = Instant.now();
        String isaCtrl = (req.getIsaControlNumber() != null && !req.getIsaControlNumber().isBlank())
                ? req.getIsaControlNumber().trim()
                : nextIsaControlNumber();
        String stCtrl = (req.getStControlNumber() != null && !req.getStControlNumber().isBlank())
                ? req.getStControlNumber().trim()
                : "0001";

        List linePayloads = new ArrayList<>();
        double totalOrderedQty = 0.0;
        for (Edi940Line line : req.getLines()) {
            totalOrderedQty += line.getOrderedQty();
            linePayloads.add(Map.ofEntries(
                    Map.entry("lineNumber", line.getLineNumber()),
                    Map.entry("skuCode", line.getSkuCode().trim()),
                    Map.entry("uom", line.getUom()),
                    Map.entry("orderedQty", line.getOrderedQty()),
                    Map.entry("requestedLotNumber", safeStr(line.getRequestedLotNumber(), "NONE"))
            ));
        }

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("orderNumber", req.getOrderNumber().trim());
        canonical.put("customerCode", req.getCustomerCode().trim());
        canonical.put("customerName", safeStr(req.getCustomerName(), req.getCustomerCode()));
        canonical.put("ownerCustomerCode", safeStr(req.getOwnerCustomerCode(), ""));
        canonical.put("carrierCode", safeStr(req.getCarrierCode(), "STANDARD_CARRIER"));
        canonical.put("shippingServiceLevel", safeStr(req.getShippingServiceLevel(), "STANDARD"));
        canonical.put("totalOrderedQty", Math.round(totalOrderedQty * 1000.0) / 1000.0);
        canonical.put("lines", linePayloads);

        EdiTransactionEnvelope inboundEnv = new EdiTransactionEnvelope();
        inboundEnv.setTenantId(tenantId);
        inboundEnv.setWarehouseId(warehouseId);
        inboundEnv.setInterchangeNumber("EDI-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        inboundEnv.setIsaControlNumber(isaCtrl);
        inboundEnv.setGsControlNumber(String.valueOf(Integer.parseInt(isaCtrl.replaceAll("[^0-9]", "1")) % 99999 + 1));
        inboundEnv.setStControlNumber(stCtrl);
        inboundEnv.setDirection("INBOUND");
        inboundEnv.setTransactionSetCode("940");
        inboundEnv.setTransactionName("Warehouse Shipping Order (EDI 940)");
        inboundEnv.setPartnerCode(partner.getPartnerCode());
        inboundEnv.setEdiStandard(partner.getEdiStandard());
        inboundEnv.setReferenceDocumentType("SALES_ORDER");
        inboundEnv.setReferenceDocumentNumber(req.getOrderNumber().trim());
        inboundEnv.setOrderNumbers(List.of(req.getOrderNumber().trim()));
        inboundEnv.setRawX12Payload(req.getRawX12Content());
        inboundEnv.setCanonicalPayload(canonical);
        inboundEnv.setTransportStatus("PROCESSED");
        inboundEnv.setTransmittedAt(now);

        // Automatically generate outbound EDI 997 Functional Acknowledgment if enabled
        if (partner.isAutoGenerateEdi997Ack()) {
            EdiTransactionEnvelope ack997 = generateEdi997Acknowledgment(
                    tenantId, warehouseId, partner, "OW", isaCtrl, "940", stCtrl, "A");
            inboundEnv.setAck997Status("ACCEPTED");
            inboundEnv.setAck997InterchangeNumber(ack997.getInterchangeNumber());
            inboundEnv.setAcknowledgedAt(now);
        } else {
            inboundEnv.setAck997Status("PENDING");
        }

        EdiTransactionEnvelope saved = ediRepository.save(inboundEnv);

        // Publish EDI_940_ORDER_RECEIVED to wms.outbound.orders so Order Management can ingest or reconcile it
        outboxPublisher.recordEvent(
                tenantId,
                "EdiTransactionEnvelope",
                saved.getId(),
                "EDI_940_ORDER_RECEIVED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("interchangeNumber", saved.getInterchangeNumber()),
                        Map.entry("partnerCode", partner.getPartnerCode()),
                        Map.entry("orderNumber", req.getOrderNumber().trim()),
                        Map.entry("customerCode", req.getCustomerCode().trim()),
                        Map.entry("carrierCode", safeStr(req.getCarrierCode(), "")),
                        Map.entry("totalOrderedQty", totalOrderedQty)
                )
        );
        return saved;
    }

    // --- Real-Time Carrier Tracking & POD Webhook ---

    @Transactional
    public CarrierShipmentTracking processCarrierTrackingWebhook(CarrierTrackingWebhookRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String trkNo = req.getTrackingNumber().trim();
        String normalizedStatus = req.getStatusCode().trim().toUpperCase();
        Instant eventTime = req.getEventTimestamp() != null ? req.getEventTimestamp() : Instant.now();

        CarrierShipmentTracking tracking = trackingRepository
                .findByTenantIdAndWarehouseIdAndTrackingNumber(tenantId, warehouseId, trkNo)
                .orElseGet(() -> {
                    CarrierShipmentTracking t = new CarrierShipmentTracking();
                    t.setTenantId(tenantId);
                    t.setWarehouseId(warehouseId);
                    t.setTrackingNumber(trkNo);
                    t.setCarrierCode(req.getCarrierCode().trim().toUpperCase());
                    t.setShipmentNumber(req.getShipmentNumber());
                    return t;
                });

        tracking.setCurrentStatus(normalizedStatus);
        tracking.setLatestHubLocation(req.getHubLocation());
        tracking.setLastUpdatedAt(eventTime);

        if ("DELIVERED".equals(normalizedStatus)) {
            tracking.setDeliveredAt(eventTime);
            tracking.setPodSignedBy(req.getPodReceiverName());
            tracking.setPodDocumentUrl(req.getPodDocumentUrl());
        }

        tracking.getMilestones().add(CarrierTrackingMilestone.builder()
                .statusCode(normalizedStatus)
                .statusDescription(safeStr(req.getStatusDescription(), normalizedStatus))
                .hubLocation(req.getHubLocation())
                .eventTimestamp(eventTime)
                .podReceiverName(req.getPodReceiverName())
                .remarks(req.getRemarks())
                .build());

        CarrierShipmentTracking saved = trackingRepository.save(tracking);

        String eventType = "DELIVERED".equals(normalizedStatus)
                ? "SHIPMENT_DELIVERED"
                : "CARRIER_TRACKING_UPDATED";

        outboxPublisher.recordEvent(
                tenantId,
                "CarrierShipmentTracking",
                saved.getId(),
                eventType,
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("trackingNumber", saved.getTrackingNumber()),
                        Map.entry("carrierCode", saved.getCarrierCode()),
                        Map.entry("shipmentNumber", safeStr(saved.getShipmentNumber(), "")),
                        Map.entry("orderNumber", safeStr(saved.getOrderNumber(), "")),
                        Map.entry("currentStatus", saved.getCurrentStatus()),
                        Map.entry("hubLocation", safeStr(saved.getLatestHubLocation(), "")),
                        Map.entry("podSignedBy", safeStr(saved.getPodSignedBy(), ""))
                )
        );
        return saved;
    }

    @Transactional
    public EdiTransactionEnvelope acknowledgeOutboundEdi(String interchangeNumber, String ackStatus) {
        EdiTransactionEnvelope env = getEdiByInterchangeNumber(interchangeNumber);
        env.setAck997Status(ackStatus != null && !ackStatus.isBlank() ? ackStatus.trim().toUpperCase() : "ACCEPTED");
        env.setAcknowledgedAt(Instant.now());
        env.setTransportStatus("ACKNOWLEDGED");
        return ediRepository.save(env);
    }

    public EdiTransactionEnvelope getEdiByInterchangeNumber(String interchangeNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return ediRepository.findByTenantIdAndWarehouseIdAndInterchangeNumber(tenantId, warehouseId, interchangeNumber)
                .orElseThrow(() -> new IllegalArgumentException("EDI transaction not found: " + interchangeNumber));
    }

    public List<EdiTransactionEnvelope> listEdiTransactions(String transactionSetCode, String referenceDocumentNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (transactionSetCode != null && !transactionSetCode.isBlank()) {
            return ediRepository.findByTenantIdAndWarehouseIdAndTransactionSetCode(
                    tenantId, warehouseId, transactionSetCode.trim().toUpperCase());
        }
        if (referenceDocumentNumber != null && !referenceDocumentNumber.isBlank()) {
            return ediRepository.findByTenantIdAndWarehouseIdAndReferenceDocumentNumber(
                    tenantId, warehouseId, referenceDocumentNumber.trim());
        }
        return ediRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public CarrierShipmentTracking getTrackingByNumber(String trackingNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return trackingRepository.findByTenantIdAndWarehouseIdAndTrackingNumber(tenantId, warehouseId, trackingNumber)
                .orElseThrow(() -> new IllegalArgumentException("Carrier tracking record not found: " + trackingNumber));
    }

    public List<CarrierShipmentTracking> listTracking(String shipmentNumber, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (shipmentNumber != null && !shipmentNumber.isBlank()) {
            return trackingRepository.findByTenantIdAndWarehouseIdAndShipmentNumber(
                    tenantId, warehouseId, shipmentNumber.trim());
        }
        if (status != null && !status.isBlank()) {
            return trackingRepository.findByTenantIdAndWarehouseIdAndCurrentStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return trackingRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- ANSI X12 Formatting & Internal Builders ---

    private EdiTransactionEnvelope buildAndSaveEdi856Asn(
            String tenantId,
            String warehouseId,
            ShipmentDispatch dispatch,
            TradingPartnerCarrierProfile partner,
            List<ShippingLabel> labels) {

        Instant now = Instant.now();
        String isaCtrl = nextIsaControlNumber();
        String gsCtrl = "85601";
        String stCtrl = "0001";
        String yymmdd = X12_YYMMDD.format(now);
        String yyyymmdd = X12_YYYYMMDD.format(now);
        String hhmm = X12_HHMM.format(now);

        List<String> segments = new ArrayList<>();
        segments.add(String.format("ISA*00*          *00*          *%s*%-15s*%s*%-15s*%s*%s*U*00401*%s*0*P*>~",
                partner.getSenderIsaQualifier(), partner.getSenderIsaId(),
                partner.getReceiverIsaQualifier(), partner.getReceiverIsaId(),
                yymmdd, hhmm, isaCtrl));
        segments.add(String.format("GS*SH*%s*%s*%s*%s*%s*X*004010~",
                partner.getGsApplicationSenderCode(), partner.getGsApplicationReceiverCode(),
                yyyymmdd, hhmm, gsCtrl));
        segments.add("ST*856*" + stCtrl + "~");
        segments.add(String.format("BSN*00*%s*%s*%s*0001~", dispatch.getShipmentNumber(), yyyymmdd, hhmm));

        // Hierarchical Level 1: Shipment (S)
        int hlSeq = 1;
        segments.add("HL*" + hlSeq + "**S~");
        segments.add(String.format("TD1*CTN*%d****G*%.2f*KG~",
                dispatch.getTotalDispatchedUnits(), dispatch.getTotalDispatchedWeightKg()));
        segments.add(String.format("TD5*B*2*%s*M*%s~",
                safeStr(dispatch.getCarrierCode(), "CARRIER"),
                safeStr(dispatch.getTransporterName(), safeStr(dispatch.getCarrierCode(), "ROAD"))));
        segments.add(String.format("TD3*TL**%s***%s~",
                safeStr(dispatch.getVehicleNumber(), "TRUCK01"),
                safeStr(dispatch.getTrailerSealNumber(), "UNSEALED")));
        segments.add("REF*BM*" + safeStr(dispatch.getBolNumber(), dispatch.getShipmentNumber()) + "~");
        if (dispatch.getProNumber() != null && !dispatch.getProNumber().isBlank()) {
            segments.add("REF*CN*" + dispatch.getProNumber() + "~");
        }
        segments.add("DTM*011*" + yyyymmdd + "~");
        segments.add("N1*SF*" + warehouseId + "*92*" + warehouseId + "~");

        // Hierarchical Level 2: Order (O) & Level 3: Tare / SSCC-18 Pack (T)
        for (DispatchedOrderSummary ord : dispatch.getOrderSummaries()) {
            hlSeq++;
            int orderHl = hlSeq;
            segments.add("HL*" + orderHl + "*1*O~");
            segments.add("PRF*" + ord.getOrderNumber() + "~");
            if (ord.getCustomerCode() != null && !ord.getCustomerCode().isBlank()) {
                segments.add("N1*ST*" + safeStr(ord.getCustomerName(), ord.getCustomerCode()) + "*92*" + ord.getCustomerCode() + "~");
            }

            for (String lpn : ord.getHandlingUnitLpns()) {
                hlSeq++;
                String sscc = labels.stream()
                        .filter(l -> lpn.equalsIgnoreCase(l.getTargetLpn()))
                        .map(ShippingLabel::getSscc18Barcode)
                        .findFirst()
                        .orElse(lpn);
                segments.add("HL*" + hlSeq + "*" + orderHl + "*T~");
                segments.add("MAN*GM*" + sscc + "~");
            }
        }

        segments.add("CTT*" + hlSeq + "~");
        int seCount = segments.size() - 1; // segments from ST through SE inclusive
        segments.add("SE*" + seCount + "*" + stCtrl + "~");
        segments.add("GE*1*" + gsCtrl + "~");
        segments.add("IEA*1*" + isaCtrl + "~");

        String rawX12 = String.join("\n", segments);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("shipmentNumber", dispatch.getShipmentNumber());
        canonical.put("loadNumber", dispatch.getLoadNumber());
        canonical.put("bolNumber", dispatch.getBolNumber());
        canonical.put("carrierCode", dispatch.getCarrierCode());
        canonical.put("vehicleNumber", dispatch.getVehicleNumber());
        canonical.put("trailerSealNumber", dispatch.getTrailerSealNumber());
        canonical.put("totalDispatchedUnits", dispatch.getTotalDispatchedUnits());
        canonical.put("totalDispatchedWeightKg", dispatch.getTotalDispatchedWeightKg());
        canonical.put("orderNumbers", dispatch.getOrderNumbers());

        EdiTransactionEnvelope env = new EdiTransactionEnvelope();
        env.setTenantId(tenantId);
        env.setWarehouseId(warehouseId);
        env.setInterchangeNumber("EDI-856-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        env.setIsaControlNumber(isaCtrl);
        env.setGsControlNumber(gsCtrl);
        env.setStControlNumber(stCtrl);
        env.setDirection("OUTBOUND");
        env.setTransactionSetCode("856");
        env.setTransactionName("Advance Ship Notice (EDI 856 ASN)");
        env.setPartnerCode(partner.getPartnerCode());
        env.setEdiStandard(partner.getEdiStandard());
        env.setReferenceDocumentType("SHIPMENT_DISPATCH");
        env.setReferenceDocumentNumber(dispatch.getShipmentNumber());
        env.setBolNumber(dispatch.getBolNumber());
        env.setOrderNumbers(dispatch.getOrderNumbers());
        env.setRawX12Payload(rawX12);
        env.setCanonicalPayload(canonical);
        env.setAck997Status("PENDING");
        env.setTransportStatus("TRANSMITTED");
        env.setTransmittedAt(now);

        EdiTransactionEnvelope saved = ediRepository.save(env);
        emitEdiTransmittedEvent(tenantId, warehouseId, saved);
        return saved;
    }

    private EdiTransactionEnvelope buildAndSaveEdi945ShippingAdvice(
            String tenantId,
            String warehouseId,
            ShipmentDispatch dispatch,
            TradingPartnerCarrierProfile partner,
            List<ShippingLabel> labels) {

        Instant now = Instant.now();
        String isaCtrl = nextIsaControlNumber();
        String gsCtrl = "94501";
        String stCtrl = "0001";
        String yymmdd = X12_YYMMDD.format(now);
        String yyyymmdd = X12_YYYYMMDD.format(now);
        String hhmm = X12_HHMM.format(now);

        List<String> segments = new ArrayList<>();
        segments.add(String.format("ISA*00*          *00*          *%s*%-15s*%s*%-15s*%s*%s*U*00401*%s*0*P*>~",
                partner.getSenderIsaQualifier(), partner.getSenderIsaId(),
                partner.getReceiverIsaQualifier(), partner.getReceiverIsaId(),
                yymmdd, hhmm, isaCtrl));
        segments.add(String.format("GS*SW*%s*%s*%s*%s*%s*X*004010~",
                partner.getGsApplicationSenderCode(), partner.getGsApplicationReceiverCode(),
                yyyymmdd, hhmm, gsCtrl));
        segments.add("ST*945*" + stCtrl + "~");
        segments.add(String.format("W06*F*%s*%s*%s**%s~",
                dispatch.getShipmentNumber(), yyyymmdd,
                safeStr(dispatch.getBolNumber(), dispatch.getShipmentNumber()),
                safeStr(dispatch.getProNumber(), dispatch.getLoadNumber())));
        segments.add("N1*WH*" + warehouseId + "*92*" + warehouseId + "~");
        segments.add(String.format("W27*M*%s*%s***%s~",
                safeStr(dispatch.getCarrierCode(), "CARRIER"),
                safeStr(dispatch.getTransporterName(), "ROAD"),
                safeStr(dispatch.getVehicleNumber(), "TRUCK01")));

        int lxSeq = 1;
        for (DispatchedOrderSummary ord : dispatch.getOrderSummaries()) {
            for (String lpn : ord.getHandlingUnitLpns()) {
                String tracking = labels.stream()
                        .filter(l -> lpn.equalsIgnoreCase(l.getTargetLpn()))
                        .map(ShippingLabel::getTrackingNumber)
                        .findFirst()
                        .orElse(lpn);
                segments.add("LX*" + (lxSeq++) + "~");
                segments.add("MAN*GM*" + lpn + "~");
                segments.add("N9*2I*" + tracking + "~");
                segments.add("N9*PO*" + ord.getOrderNumber() + "~");
            }
        }

        segments.add(String.format("W03*%d*%.2f*KG~",
                dispatch.getTotalDispatchedUnits(), dispatch.getTotalDispatchedWeightKg()));
        int seCount = segments.size() - 1;
        segments.add("SE*" + seCount + "*" + stCtrl + "~");
        segments.add("GE*1*" + gsCtrl + "~");
        segments.add("IEA*1*" + isaCtrl + "~");

        String rawX12 = String.join("\n", segments);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("shipmentNumber", dispatch.getShipmentNumber());
        canonical.put("bolNumber", dispatch.getBolNumber());
        canonical.put("gateOutPassNumber", dispatch.getGateOutPassNumber());
        canonical.put("orderSummaries", dispatch.getOrderSummaries());

        EdiTransactionEnvelope env = new EdiTransactionEnvelope();
        env.setTenantId(tenantId);
        env.setWarehouseId(warehouseId);
        env.setInterchangeNumber("EDI-945-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        env.setIsaControlNumber(isaCtrl);
        env.setGsControlNumber(gsCtrl);
        env.setStControlNumber(stCtrl);
        env.setDirection("OUTBOUND");
        env.setTransactionSetCode("945");
        env.setTransactionName("Warehouse Shipping Advice (EDI 945)");
        env.setPartnerCode(partner.getPartnerCode());
        env.setEdiStandard(partner.getEdiStandard());
        env.setReferenceDocumentType("SHIPMENT_DISPATCH");
        env.setReferenceDocumentNumber(dispatch.getShipmentNumber());
        env.setBolNumber(dispatch.getBolNumber());
        env.setOrderNumbers(dispatch.getOrderNumbers());
        env.setRawX12Payload(rawX12);
        env.setCanonicalPayload(canonical);
        env.setAck997Status("PENDING");
        env.setTransportStatus("TRANSMITTED");
        env.setTransmittedAt(now);

        EdiTransactionEnvelope saved = ediRepository.save(env);
        emitEdiTransmittedEvent(tenantId, warehouseId, saved);
        return saved;
    }

    private EdiTransactionEnvelope generateEdi997Acknowledgment(
            String tenantId,
            String warehouseId,
            TradingPartnerCarrierProfile partner,
            String functionalIdCode,
            String origIsaCtrl,
            String origSetCode,
            String origStCtrl,
            String ackCode) {

        Instant now = Instant.now();
        String isaCtrl = nextIsaControlNumber();
        String yymmdd = X12_YYMMDD.format(now);
        String yyyymmdd = X12_YYYYMMDD.format(now);
        String hhmm = X12_HHMM.format(now);

        String raw997 = String.join("\n", List.of(
                String.format("ISA*00*          *00*          *%s*%-15s*%s*%-15s*%s*%s*U*00401*%s*0*P*>~",
                        partner.getSenderIsaQualifier(), partner.getSenderIsaId(),
                        partner.getReceiverIsaQualifier(), partner.getReceiverIsaId(),
                        yymmdd, hhmm, isaCtrl),
                String.format("GS*FA*%s*%s*%s*%s*99701*X*004010~",
                        partner.getGsApplicationSenderCode(), partner.getGsApplicationReceiverCode(),
                        yyyymmdd, hhmm),
                "ST*997*0001~",
                "AK1*" + functionalIdCode + "*" + origIsaCtrl + "~",
                "AK2*" + origSetCode + "*" + origStCtrl + "~",
                "AK5*" + ackCode + "~",
                "AK9*" + ackCode + "*1*1*1~",
                "SE*6*0001~",
                "GE*1*99701~",
                "IEA*1*" + isaCtrl + "~"
        ));

        EdiTransactionEnvelope ackEnv = new EdiTransactionEnvelope();
        ackEnv.setTenantId(tenantId);
        ackEnv.setWarehouseId(warehouseId);
        ackEnv.setInterchangeNumber("EDI-997-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        ackEnv.setIsaControlNumber(isaCtrl);
        ackEnv.setGsControlNumber("99701");
        ackEnv.setStControlNumber("0001");
        ackEnv.setDirection("OUTBOUND");
        ackEnv.setTransactionSetCode("997");
        ackEnv.setTransactionName("Functional Acknowledgment (EDI 997)");
        ackEnv.setPartnerCode(partner.getPartnerCode());
        ackEnv.setEdiStandard(partner.getEdiStandard());
        ackEnv.setReferenceDocumentType("EDI_" + origSetCode);
        ackEnv.setReferenceDocumentNumber(origIsaCtrl);
        ackEnv.setRawX12Payload(raw997);
        ackEnv.setAck997Status("NOT_REQUIRED");
        ackEnv.setTransportStatus("TRANSMITTED");
        ackEnv.setTransmittedAt(now);

        return ediRepository.save(ackEnv);
    }

    private void initializeCarrierTrackingRecords(
            String tenantId,
            String warehouseId,
            ShipmentDispatch dispatch,
            List<ShippingLabel> labels) {

        Instant now = dispatch.getDispatchedAt() != null ? dispatch.getDispatchedAt() : Instant.now();
        String carrier = safeStr(dispatch.getCarrierCode(), "STANDARD_CARRIER");

        for (ShippingLabel lbl : labels) {
            String trkNo = (lbl.getTrackingNumber() != null && !lbl.getTrackingNumber().isBlank())
                    ? lbl.getTrackingNumber().trim()
                    : lbl.getSscc18Barcode();
            if (trkNo == null || trkNo.isBlank()) {
                continue;
            }

            if (trackingRepository.findByTenantIdAndWarehouseIdAndTrackingNumber(tenantId, warehouseId, trkNo).isPresent()) {
                continue;
            }

            CarrierShipmentTracking trk = new CarrierShipmentTracking();
            trk.setTenantId(tenantId);
            trk.setWarehouseId(warehouseId);
            trk.setTrackingNumber(trkNo);
            trk.setCarrierCode(carrier);
            trk.setShipmentNumber(dispatch.getShipmentNumber());
            trk.setLoadNumber(dispatch.getLoadNumber());
            trk.setBolNumber(dispatch.getBolNumber());
            trk.setOrderNumber(lbl.getOrderNumber());
            trk.setCartonLpn(lbl.getTargetLpn());
            trk.setSscc18Barcode(lbl.getSscc18Barcode());
            trk.setCustomerCode(lbl.getCustomerCode());
            trk.setCurrentStatus("MANIFESTED");
            trk.setLatestHubLocation(warehouseId);
            trk.setLastUpdatedAt(now);
            trk.getMilestones().add(CarrierTrackingMilestone.builder()
                    .statusCode("MANIFESTED")
                    .statusDescription("Dispatched from warehouse " + warehouseId + " under BOL " + dispatch.getBolNumber())
                    .hubLocation(warehouseId)
                    .eventTimestamp(now)
                    .build());

            trackingRepository.save(trk);
        }
    }

    private TradingPartnerCarrierProfile resolvePartnerProfile(
            String tenantId, String warehouseId, String explicitPartnerCode, String fallbackCarrierCode) {

        if (explicitPartnerCode != null && !explicitPartnerCode.isBlank()) {
            Optional<TradingPartnerCarrierProfile> explicit = partnerRepository
                    .findByTenantIdAndWarehouseIdAndPartnerCode(
                            tenantId, warehouseId, explicitPartnerCode.trim().toUpperCase());
            if (explicit.isPresent()) {
                return explicit.get();
            }
        }

        List<TradingPartnerCarrierProfile> activePartners = partnerRepository
                .findByTenantIdAndWarehouseIdAndActiveTrue(tenantId, warehouseId);

        if (fallbackCarrierCode != null && !fallbackCarrierCode.isBlank()) {
            Optional<TradingPartnerCarrierProfile> carrierMatch = activePartners.stream()
                    .filter(p -> fallbackCarrierCode.equalsIgnoreCase(p.getPartnerCode()))
                    .findFirst();
            if (carrierMatch.isPresent()) {
                return carrierMatch.get();
            }
        }

        return activePartners.stream()
                .findFirst()
                .orElseGet(() -> {
                    TradingPartnerCarrierProfile defaultPartner = new TradingPartnerCarrierProfile();
                    defaultPartner.setPartnerCode(safeStr(explicitPartnerCode, safeStr(fallbackCarrierCode, tenantId + "_EDI")));
                    defaultPartner.setReceiverIsaId(defaultPartner.getPartnerCode());
                    defaultPartner.setGsApplicationReceiverCode(defaultPartner.getPartnerCode());
                    defaultPartner.setEdiStandard("ANSI_X12_4010");
                    defaultPartner.setAutoSendEdi856OnDispatch(true);
                    defaultPartner.setAutoSendEdi945OnDispatch(true);
                    defaultPartner.setAutoGenerateEdi997Ack(true);
                    return defaultPartner;
                });
    }

    private void emitEdiTransmittedEvent(String tenantId, String warehouseId, EdiTransactionEnvelope env) {
        outboxPublisher.recordEvent(
                tenantId,
                "EdiTransactionEnvelope",
                env.getId(),
                "EDI_DOCUMENT_TRANSMITTED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("interchangeNumber", env.getInterchangeNumber()),
                        Map.entry("transactionSetCode", env.getTransactionSetCode()),
                        Map.entry("partnerCode", env.getPartnerCode()),
                        Map.entry("referenceDocumentNumber", env.getReferenceDocumentNumber()),
                        Map.entry("bolNumber", safeStr(env.getBolNumber(), "")),
                        Map.entry("transportStatus", env.getTransportStatus())
                )
        );
    }

    private String nextIsaControlNumber() {
        int seq = ThreadLocalRandom.current().nextInt(100000, 999999999);
        return String.format("%09d", seq);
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