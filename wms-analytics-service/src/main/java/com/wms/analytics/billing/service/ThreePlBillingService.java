package com.wms.analytics.billing.service;

import com.wms.analytics.billing.dto.GenerateInvoiceRequest;
import com.wms.analytics.billing.dto.RecordVasChargeRequest;
import com.wms.analytics.billing.dto.RunStorageAccrualRequest;
import com.wms.analytics.billing.model.BillingInvoice;
import com.wms.analytics.billing.model.BillingInvoiceLine;
import com.wms.analytics.billing.model.BillingRateCard;
import com.wms.analytics.billing.model.BillingRateRule;
import com.wms.analytics.billing.model.ChargeableActivityRecord;
import com.wms.analytics.billing.repository.BillingInvoiceRepository;
import com.wms.analytics.billing.repository.BillingRateCardRepository;
import com.wms.analytics.billing.repository.ChargeableActivityRepository;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient.SnapshotRow;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ThreePlBillingService {

    private static final String BILLING_TOPIC = "wms.analytics.billing";

    private final BillingRateCardRepository rateCardRepository;
    private final ChargeableActivityRepository activityRepository;
    private final BillingInvoiceRepository invoiceRepository;
    private final CrossServiceSnapshotClient snapshotClient;
    private final OutboxPublisher outboxPublisher;

    // --- Rate Card Administration ---

    @Transactional
    public BillingRateCard createRateCard(BillingRateCard rateCard) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        rateCardRepository.findByTenantIdAndWarehouseIdAndRateCardCode(
                        tenantId, warehouseId, rateCard.getRateCardCode())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Billing rate card already exists: " + rateCard.getRateCardCode());
                });

        rateCard.setTenantId(tenantId);
        rateCard.setWarehouseId(warehouseId);
        if (rateCard.getStatus() == null || rateCard.getStatus().isBlank()) {
            rateCard.setStatus("ACTIVE");
        }
        for (BillingRateRule rule : rateCard.getRateRules()) {
            rule.setActivityType(rule.getActivityType().trim().toUpperCase());
            rule.setBillingUom(rule.getBillingUom().trim().toUpperCase());
        }
        return rateCardRepository.save(rateCard);
    }

    public List<BillingRateCard> listRateCards(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return rateCardRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return rateCardRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Event-Driven Automated Activity Metering ---

    @Transactional
    public void meterDomainEvent(
            String tenantId,
            String warehouseId,
            String eventType,
            Map<String, Object> payload) {

        String normalized = eventType.trim().toUpperCase();
        String activityType;
        String refDocType;
        String refDocNo;
        double qty;
        String billingUom;
        String skuCode = extractStr(payload, "skuCode");
        String lpn = extractStr(payload, "lpn");
        String operatorId;
        String description;

        switch (normalized) {
            case "GRN_COMPLETED" -> {
                activityType = "INBOUND_RECEIVING";
                refDocType = "GRN";
                refDocNo = extractStr(payload, "grnNumber");
                qty = parseDouble(payload.get("totalReceivedQty"));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "receivedBy");
                description = "Inbound receiving handling for GRN " + refDocNo;
            }
            case "QC_COMPLETED" -> {
                activityType = "QC_INSPECTION";
                refDocType = "QUALITY_INSPECTION";
                refDocNo = extractStr(payload, "inspectionNumber");
                qty = parseDouble(payload.get("acceptedQty")) + parseDouble(payload.get("rejectedQty"));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "inspectedBy");
                description = "Quality control inspection " + refDocNo;
            }
            case "PUTAWAY_COMPLETED" -> {
                activityType = "PUTAWAY_HANDLING";
                refDocType = "PUTAWAY_TASK";
                refDocNo = extractStr(payload, "taskNumber");
                qty = parseDouble(payload.get("quantity"));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "completedBy");
                description = "Directed putaway task " + refDocNo;
            }
            case "PICK_TASK_COMPLETED" -> {
                activityType = "PICKING_HANDLING";
                refDocType = "PICK_TASK";
                refDocNo = extractStr(payload, "pickTaskNumber");
                qty = parseDouble(payload.get("totalPickedQty"));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "completedBy");
                description = "Outbound pick execution for task " + refDocNo;
            }
            case "CARTON_SEALED" -> {
                activityType = "PACKING_CARTON";
                refDocType = "PACKED_CARTON";
                refDocNo = extractStr(payload, "cartonLpn");
                lpn = refDocNo;
                qty = 1.0;
                billingUom = "CARTON";
                operatorId = extractStr(payload, "sealedBy");
                description = "Outbound carton packing & sealing (" + refDocNo + ")";
            }
            case "LABEL_PRINTED" -> {
                activityType = "LABEL_PRINTING";
                refDocType = "SHIPPING_LABEL";
                refDocNo = extractStr(payload, "labelNumber");
                lpn = extractStr(payload, "targetLpn");
                qty = 1.0;
                billingUom = "LABEL";
                operatorId = "LABEL_ENGINE";
                description = "Thermal shipping/SSCC label generation (" + refDocNo + ")";
            }
            case "SHIPMENT_DISPATCHED" -> {
                activityType = "DISPATCH_LOAD";
                refDocType = "SHIPMENT_DISPATCH";
                refDocNo = extractStr(payload, "shipmentNumber");
                qty = Math.max(1.0, parseDouble(payload.get("totalDispatchedUnits")));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "dispatchedBy");
                description = "Outbound shipment dispatch & BOL release (" + refDocNo + ")";
            }
            case "RMA_DISPOSITION_COMPLETED" -> {
                activityType = "RMA_PROCESSING";
                refDocType = "RETURN_AUTHORIZATION";
                refDocNo = extractStr(payload, "rmaNumber");
                qty = parseDouble(payload.get("totalRestockedQty"))
                        + parseDouble(payload.get("totalQuarantinedQty"))
                        + parseDouble(payload.get("totalScrappedQty"));
                billingUom = "UNIT";
                operatorId = extractStr(payload, "inspectedBy");
                description = "Reverse logistics RMA inspection & disposition (" + refDocNo + ")";
            }
            default -> {
                return;
            }
        }

        if (qty <= 0.0) {
            return;
        }

        String sourceKey = normalized + ":" + refDocNo;
        if (activityRepository.findByTenantIdAndWarehouseIdAndSourceEventKey(tenantId, warehouseId, sourceKey).isPresent()) {
            return;
        }

        String ownerCode = extractStr(payload, "ownerCustomerCode");
        Optional<BillingRateCard> rateCardOpt = resolveActiveRateCard(tenantId, warehouseId, ownerCode);
        if (rateCardOpt.isEmpty()) {
            return; // No active 3PL rate card configured for this tenant/owner
        }

        BillingRateCard card = rateCardOpt.get();
        Optional<BillingRateRule> ruleOpt = findMatchingRule(card, activityType, null);
        if (ruleOpt.isEmpty()) {
            return; // Activity type not billed under this customer's contract
        }

        BillingRateRule rule = ruleOpt.get();
        ChargeableActivityRecord record = buildRatedActivity(
                tenantId, warehouseId, card, rule, sourceKey, LocalDate.now(ZoneOffset.UTC),
                ownerCode, activityType, rule.getServiceSubCode(), description,
                refDocType, refDocNo, skuCode, lpn, qty, rule.getBillingUom(),
                rule.getUnitRate(), rule.getInternalCostRate(), operatorId, payload
        );
        activityRepository.save(record);
    }

    // --- Value-Added Services (VAS) Manual Charge Capture ---

    @Transactional
    public ChargeableActivityRecord recordVasCharge(RecordVasChargeRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Optional<BillingRateCard> cardOpt = resolveActiveRateCard(tenantId, warehouseId, req.getOwnerCustomerCode());
        BillingRateCard card = cardOpt.orElse(null);

        double unitRate = 0.0;
        double internalCost = 0.0;
        String uom = req.getBillingUom() != null ? req.getBillingUom().trim().toUpperCase() : "UNIT";
        String cardCode = card != null ? card.getRateCardCode() : "AD_HOC_VAS";
        String currency = card != null && card.getCurrency() != null ? card.getCurrency() : "INR";

        if (card != null) {
            Optional<BillingRateRule> vasRule = findMatchingRule(card, "VAS_SERVICE", req.getServiceSubCode());
            if (vasRule.isPresent()) {
                unitRate = vasRule.get().getUnitRate();
                internalCost = vasRule.get().getInternalCostRate() != null ? vasRule.get().getInternalCostRate() : 0.0;
                uom = vasRule.get().getBillingUom();
            }
        }

        if (req.getOverrideUnitRate() != null) {
            unitRate = req.getOverrideUnitRate();
        }
        if (req.getOverrideInternalUnitCost() != null) {
            internalCost = req.getOverrideInternalUnitCost();
        }
        if (unitRate <= 0.0) {
            throw new IllegalArgumentException(
                    "No VAS_SERVICE rate found for subCode=" + req.getServiceSubCode() + " and no overrideUnitRate supplied");
        }

        String refNo = (req.getReferenceDocumentNumber() != null && !req.getReferenceDocumentNumber().isBlank())
                ? req.getReferenceDocumentNumber().trim()
                : "VAS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        LocalDate date = req.getActivityDate() != null ? req.getActivityDate() : LocalDate.now(ZoneOffset.UTC);
        String sourceKey = "VAS:" + refNo + ":" + UUID.randomUUID().toString().substring(0, 6);

        ChargeableActivityRecord record = new ChargeableActivityRecord();
        record.setTenantId(tenantId);
        record.setWarehouseId(warehouseId);
        record.setActivityNumber("CHG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        record.setSourceEventKey(sourceKey);
        record.setActivityDate(date);
        record.setOccurredAt(Instant.now());
        record.setOwnerCustomerCode(req.getOwnerCustomerCode());
        record.setRateCardCode(cardCode);
        record.setActivityType("VAS_SERVICE");
        record.setServiceSubCode(req.getServiceSubCode().trim().toUpperCase());
        record.setDescription(req.getDescription().trim());
        record.setReferenceDocumentType(req.getReferenceDocumentType());
        record.setReferenceDocumentNumber(refNo);
        record.setSkuCode(req.getSkuCode());
        record.setLpn(req.getLpn());
        record.setQuantity(req.getQuantity());
        record.setBillingUom(uom);
        record.setAppliedUnitRate(unitRate);
        record.setInternalUnitCost(internalCost);

        double gross = round2(req.getQuantity() * unitRate);
        double cost = round2(req.getQuantity() * internalCost);
        record.setGrossChargeAmount(gross);
        record.setInternalTotalCost(cost);
        record.setGrossMarginAmount(round2(gross - cost));
        record.setCurrency(currency);
        record.setPerformedByOperatorId(req.getOperatorId());
        record.setBillingStatus("UNBILLED");
        record.setMetadata(req.getMetadata());

        return activityRepository.save(record);
    }

    // --- Daily Storage Rent Accrual Engine ---

    @Transactional
    public ChargeableActivityRecord runDailyStorageAccrual(RunStorageAccrualRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        LocalDate accrualDate = req.getAccrualDate() != null ? req.getAccrualDate() : LocalDate.now(ZoneOffset.UTC);
        String basis = req.getStorageBasis() != null ? req.getStorageBasis().trim().toUpperCase() : "LPN_DAY";
        String ownerCode = req.getOwnerCustomerCode();

        String sourceKey = "STORAGE:" + accrualDate + ":" + basis + ":" + (ownerCode != null ? ownerCode : "TENANT");
        Optional<ChargeableActivityRecord> existing = activityRepository
                .findByTenantIdAndWarehouseIdAndSourceEventKey(tenantId, warehouseId, sourceKey);
        if (existing.isPresent()) {
            return existing.get();
        }

        BillingRateCard card = resolveActiveRateCard(tenantId, warehouseId, ownerCode)
                .orElseThrow(() -> new IllegalStateException("No active BillingRateCard found for storage accrual"));
        BillingRateRule storageRule = findMatchingRule(card, "STORAGE_DAILY", null)
                .orElseThrow(() -> new IllegalStateException("No active STORAGE_DAILY rule on rate card " + card.getRateCardCode()));

        List<SnapshotRow> balances = snapshotClient.fetchInventoryBalances(tenantId, warehouseId);
        Set<String> uniqueLpns = new HashSet<>();
        Set<String> uniqueBins = new HashSet<>();
        double totalOnHandUnits = 0.0;

        for (SnapshotRow row : balances) {
            double onHand = parseDouble(row.get("onHandQty"));
            if (onHand <= 0.0) {
                continue;
            }
            if (ownerCode != null && !ownerCode.isBlank()) {
                String rowOwner = row.get("ownerCustomerCode") != null ? String.valueOf(row.get("ownerCustomerCode")) : "";
                if (!ownerCode.equalsIgnoreCase(rowOwner)) {
                    continue;
                }
            }
            uniqueLpns.add(String.valueOf(row.get("lpn")));
            uniqueBins.add(String.valueOf(row.get("locationCode")));
            totalOnHandUnits += onHand;
        }

        double billableQty = switch (basis) {
            case "BIN_DAY" -> uniqueBins.size();
            case "UNIT_DAY" -> round3(totalOnHandUnits);
            default -> uniqueLpns.size();
        };

        if (billableQty <= 0.0) {
            throw new IllegalStateException("Zero active inventory found for storage accrual on " + accrualDate);
        }

        ChargeableActivityRecord record = buildRatedActivity(
                tenantId, warehouseId, card, storageRule, sourceKey, accrualDate,
                ownerCode, "STORAGE_DAILY", basis,
                "Daily warehouse storage rent (" + accrualDate + " - " + billableQty + " " + storageRule.getBillingUom() + ")",
                "STORAGE_SNAPSHOT", "STG-RENT-" + accrualDate, null, null,
                billableQty, storageRule.getBillingUom(), storageRule.getUnitRate(),
                storageRule.getInternalCostRate(), req.getOperatorId(),
                Map.ofEntries(
                        Map.entry("uniqueLpns", uniqueLpns.size()),
                        Map.entry("uniqueBins", uniqueBins.size()),
                        Map.entry("totalOnHandUnits", round3(totalOnHandUnits))
                )
        );

        return activityRepository.save(record);
    }

    // --- Period-End Invoice Generation & Lifecycle ---

    @Transactional
    public BillingInvoice generatePeriodInvoice(GenerateInvoiceRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        if (req.getPeriodEndDate().isBefore(req.getPeriodStartDate())) {
            throw new IllegalArgumentException("periodEndDate cannot be before periodStartDate");
        }

        List<ChargeableActivityRecord> unbilled = activityRepository
                .findByTenantIdAndWarehouseIdAndBillingStatusAndActivityDateBetween(
                        tenantId, warehouseId, "UNBILLED", req.getPeriodStartDate(), req.getPeriodEndDate())
                .stream()
                .filter(a -> req.getOwnerCustomerCode() == null || req.getOwnerCustomerCode().isBlank()
                        || req.getOwnerCustomerCode().equalsIgnoreCase(a.getOwnerCustomerCode()))
                .toList();

        if (unbilled.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "No UNBILLED chargeable activities found between %s and %s",
                    req.getPeriodStartDate(), req.getPeriodEndDate()
            ));
        }

        Optional<BillingRateCard> cardOpt = resolveActiveRateCard(tenantId, warehouseId, req.getOwnerCustomerCode());
        double taxRatePct = cardOpt.map(c -> c.getTaxRatePct() != null ? c.getTaxRatePct() : 18.0).orElse(18.0);
        double mmg = (req.isApplyMinimumMonthlyGuarantee() && cardOpt.isPresent()
                && cardOpt.get().getMinimumMonthlyGuarantee() != null)
                ? cardOpt.get().getMinimumMonthlyGuarantee()
                : 0.0;
        int paymentTerms = cardOpt.map(c -> c.getPaymentTermsDays() != null ? c.getPaymentTermsDays() : 30).orElse(30);
        String currency = cardOpt.map(c -> c.getCurrency() != null ? c.getCurrency() : "INR").orElse("INR");
        String rateCardCode = cardOpt.map(BillingRateCard::getRateCardCode).orElse(unbilled.getFirst().getRateCardCode());

        String invoiceNumber = (req.getInvoiceNumber() != null && !req.getInvoiceNumber().isBlank())
                ? req.getInvoiceNumber().trim()
                : "INV-3PL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        invoiceRepository.findByTenantIdAndWarehouseIdAndInvoiceNumber(tenantId, warehouseId, invoiceNumber)
                .ifPresent(dup -> {
                    throw new IllegalArgumentException("Billing invoice already exists: " + invoiceNumber);
                });

        // Group activities by (activityType | serviceSubCode | billingUom | appliedUnitRate)
        Map<String, LineAccumulator> grouped = new LinkedHashMap<>();
        double totalInternalCost = 0.0;

        for (ChargeableActivityRecord act : unbilled) {
            String sub = act.getServiceSubCode() != null ? act.getServiceSubCode() : "STD";
            String key = act.getActivityType() + "|" + sub + "|" + act.getBillingUom() + "|" + act.getAppliedUnitRate();

            LineAccumulator acc = grouped.computeIfAbsent(key, k -> new LineAccumulator(
                    act.getActivityType(), act.getServiceSubCode(), act.getDescription(),
                    act.getBillingUom(), act.getAppliedUnitRate()
            ));
            acc.add(act.getQuantity(), act.getGrossChargeAmount());
            totalInternalCost += (act.getInternalTotalCost() != null ? act.getInternalTotalCost() : 0.0);

            act.setBillingStatus("INVOICED");
            act.setInvoiceNumber(invoiceNumber);
        }
        activityRepository.saveAll(unbilled);

        List<BillingInvoiceLine> invoiceLines = new ArrayList<>();
        int lineSeq = 1;
        double activitySubtotal = 0.0;

        for (LineAccumulator acc : grouped.values()) {
            double lineAmt = round2(acc.amountSum);
            double lineTax = round2(lineAmt * (taxRatePct / 100.0));
            activitySubtotal += lineAmt;

            invoiceLines.add(BillingInvoiceLine.builder()
                    .lineNumber(lineSeq++)
                    .activityType(acc.activityType)
                    .serviceSubCode(acc.serviceSubCode)
                    .description(acc.description)
                    .billingUom(acc.billingUom)
                    .totalQuantity(round3(acc.qtySum))
                    .unitRate(acc.unitRate)
                    .lineAmount(lineAmt)
                    .taxAmount(lineTax)
                    .totalLineAmountWithTax(round2(lineAmt + lineTax))
                    .activityRecordCount(acc.recordCount)
                    .build());
        }

        activitySubtotal = round2(activitySubtotal);
        double mmgTopUp = 0.0;
        if (mmg > activitySubtotal) {
            mmgTopUp = round2(mmg - activitySubtotal);
            double mmgTax = round2(mmgTopUp * (taxRatePct / 100.0));
            invoiceLines.add(BillingInvoiceLine.builder()
                    .lineNumber(lineSeq)
                    .activityType("MINIMUM_MONTHLY_GUARANTEE")
                    .serviceSubCode("MMG_TOPUP")
                    .description("Minimum Monthly Guarantee (MMG) Contract Top-Up")
                    .billingUom("MONTH")
                    .totalQuantity(1.0)
                    .unitRate(mmgTopUp)
                    .lineAmount(mmgTopUp)
                    .taxAmount(mmgTax)
                    .totalLineAmountWithTax(round2(mmgTopUp + mmgTax))
                    .activityRecordCount(0)
                    .build());
        }

        double taxableSubtotal = round2(activitySubtotal + mmgTopUp);
        double totalTax = round2(taxableSubtotal * (taxRatePct / 100.0));
        double grandTotal = round2(taxableSubtotal + totalTax);
        double costRounded = round2(totalInternalCost);
        double marginAmount = round2(taxableSubtotal - costRounded);
        double marginPct = taxableSubtotal > 0.0 ? round2((marginAmount / taxableSubtotal) * 100.0) : 0.0;

        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        BillingInvoice invoice = new BillingInvoice();
        invoice.setTenantId(tenantId);
        invoice.setWarehouseId(warehouseId);
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setRateCardCode(rateCardCode);
        invoice.setOwnerCustomerCode(req.getOwnerCustomerCode());
        invoice.setCustomerName(req.getCustomerName() != null
                ? req.getCustomerName()
                : cardOpt.map(BillingRateCard::getOwnerCustomerName).orElse(tenantId));
        invoice.setPeriodStartDate(req.getPeriodStartDate());
        invoice.setPeriodEndDate(req.getPeriodEndDate());
        invoice.setInvoiceDate(today);
        invoice.setDueDate(today.plusDays(paymentTerms));
        invoice.setCurrency(currency);
        invoice.setTaxRatePct(taxRatePct);
        invoice.setActivitySubtotalAmount(activitySubtotal);
        invoice.setMinimumGuaranteeTopUpAmount(mmgTopUp);
        invoice.setTaxableSubtotalAmount(taxableSubtotal);
        invoice.setTotalTaxAmount(totalTax);
        invoice.setGrandTotalAmount(grandTotal);
        invoice.setTotalInternalCostAmount(costRounded);
        invoice.setNetGrossMarginAmount(marginAmount);
        invoice.setGrossMarginPct(marginPct);
        invoice.setTotalMeteredActivitiesCount(unbilled.size());
        invoice.setLines(invoiceLines);
        invoice.setGeneratedByOperatorId(req.getOperatorId());
        invoice.setStatus("DRAFT");
        invoice.setRemarks(req.getRemarks());
        invoice.setCustomAttributes(req.getCustomAttributes());

        return invoiceRepository.save(invoice);
    }

    @Transactional
    public BillingInvoice approveAndIssueInvoice(String invoiceNumber, String controllerId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        BillingInvoice invoice = getByInvoiceNumber(invoiceNumber);
        if ("VOIDED".equals(invoice.getStatus()) || "PAID".equals(invoice.getStatus())) {
            throw new IllegalStateException("Cannot issue invoice in status: " + invoice.getStatus());
        }

        Instant now = Instant.now();
        invoice.setApprovedByControllerId(controllerId != null && !controllerId.isBlank() ? controllerId : "FIN_CONTROLLER");
        invoice.setApprovedAt(now);
        invoice.setIssuedAt(now);
        invoice.setStatus("ISSUED");

        BillingInvoice saved = invoiceRepository.save(invoice);

        outboxPublisher.recordEvent(
                tenantId,
                "BillingInvoice",
                saved.getId(),
                "BILLING_INVOICE_ISSUED",
                BILLING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("invoiceNumber", saved.getInvoiceNumber()),
                        Map.entry("ownerCustomerCode", safeStr(saved.getOwnerCustomerCode(), tenantId)),
                        Map.entry("periodStartDate", saved.getPeriodStartDate().toString()),
                        Map.entry("periodEndDate", saved.getPeriodEndDate().toString()),
                        Map.entry("taxableSubtotalAmount", saved.getTaxableSubtotalAmount()),
                        Map.entry("totalTaxAmount", saved.getTotalTaxAmount()),
                        Map.entry("grandTotalAmount", saved.getGrandTotalAmount()),
                        Map.entry("grossMarginPct", saved.getGrossMarginPct()),
                        Map.entry("issuedBy", saved.getApprovedByControllerId())
                )
        );
        return saved;
    }

    @Transactional
    public BillingInvoice markInvoicePaid(String invoiceNumber, String paymentReference) {
        BillingInvoice invoice = getByInvoiceNumber(invoiceNumber);
        if (!"ISSUED".equals(invoice.getStatus())) {
            throw new IllegalStateException("Only ISSUED invoices can be marked PAID. Current: " + invoice.getStatus());
        }
        invoice.setStatus("PAID");
        invoice.setPaidAt(Instant.now());
        invoice.setPaymentReference(paymentReference != null && !paymentReference.isBlank()
                ? paymentReference.trim()
                : "PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public BillingInvoice voidInvoice(String invoiceNumber, String reason) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        BillingInvoice invoice = getByInvoiceNumber(invoiceNumber);
        if ("PAID".equals(invoice.getStatus())) {
            throw new IllegalStateException("Cannot void a PAID invoice");
        }

        // Release metered activities back to UNBILLED so they can be re-invoiced cleanly
        List<ChargeableActivityRecord> linkedActivities = activityRepository
                .findByTenantIdAndWarehouseIdAndInvoiceNumber(tenantId, warehouseId, invoiceNumber);
        for (ChargeableActivityRecord act : linkedActivities) {
            act.setBillingStatus("UNBILLED");
            act.setInvoiceNumber(null);
        }
        activityRepository.saveAll(linkedActivities);

        invoice.setStatus("VOIDED");
        invoice.setRemarks(reason != null && !reason.isBlank() ? reason : "Invoice voided");
        return invoiceRepository.save(invoice);
    }

    public BillingInvoice getByInvoiceNumber(String invoiceNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return invoiceRepository.findByTenantIdAndWarehouseIdAndInvoiceNumber(tenantId, warehouseId, invoiceNumber)
                .orElseThrow(() -> new IllegalArgumentException("Billing invoice not found: " + invoiceNumber));
    }

    public List<BillingInvoice> listInvoices(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return invoiceRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return invoiceRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<ChargeableActivityRecord> listActivities(String billingStatus, LocalDate fromDate, LocalDate toDate) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (billingStatus != null && !billingStatus.isBlank() && fromDate != null && toDate != null) {
            return activityRepository.findByTenantIdAndWarehouseIdAndBillingStatusAndActivityDateBetween(
                    tenantId, warehouseId, billingStatus.toUpperCase(), fromDate, toDate);
        }
        return activityRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Internal Helpers ---

    private Optional<BillingRateCard> resolveActiveRateCard(
            String tenantId, String warehouseId, String ownerCustomerCode) {

        List<BillingRateCard> activeCards = rateCardRepository
                .findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, "ACTIVE");

        if (ownerCustomerCode != null && !ownerCustomerCode.isBlank()) {
            Optional<BillingRateCard> ownerSpecific = activeCards.stream()
                    .filter(c -> ownerCustomerCode.equalsIgnoreCase(c.getOwnerCustomerCode()))
                    .findFirst();
            if (ownerSpecific.isPresent()) {
                return ownerSpecific;
            }
        }
        return activeCards.stream()
                .filter(c -> c.getOwnerCustomerCode() == null || c.getOwnerCustomerCode().isBlank())
                .findFirst()
                .or(() -> activeCards.stream().findFirst());
    }

    private Optional<BillingRateRule> findMatchingRule(
            BillingRateCard card, String activityType, String serviceSubCode) {

        return card.getRateRules().stream()
                .filter(BillingRateRule::isActive)
                .filter(r -> activityType.equalsIgnoreCase(r.getActivityType()))
                .filter(r -> serviceSubCode == null || serviceSubCode.isBlank()
                        || r.getServiceSubCode() == null || r.getServiceSubCode().isBlank()
                        || serviceSubCode.equalsIgnoreCase(r.getServiceSubCode()))
                .findFirst();
    }

    private ChargeableActivityRecord buildRatedActivity(
            String tenantId,
            String warehouseId,
            BillingRateCard card,
            BillingRateRule rule,
            String sourceEventKey,
            LocalDate activityDate,
            String ownerCustomerCode,
            String activityType,
            String serviceSubCode,
            String description,
            String refDocType,
            String refDocNo,
            String skuCode,
            String lpn,
            double quantity,
            String billingUom,
            double unitRate,
            Double internalCostRate,
            String operatorId,
            Map<String, Object> metadata) {

        double costRate = internalCostRate != null ? internalCostRate : 0.0;
        double grossCharge = round2(quantity * unitRate);
        double totalCost = round2(quantity * costRate);

        ChargeableActivityRecord rec = new ChargeableActivityRecord();
        rec.setTenantId(tenantId);
        rec.setWarehouseId(warehouseId);
        rec.setActivityNumber("CHG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        rec.setSourceEventKey(sourceEventKey);
        rec.setActivityDate(activityDate);
        rec.setOccurredAt(Instant.now());
        rec.setOwnerCustomerCode(ownerCustomerCode);
        rec.setRateCardCode(card.getRateCardCode());
        rec.setActivityType(activityType);
        rec.setServiceSubCode(serviceSubCode);
        rec.setDescription(description);
        rec.setReferenceDocumentType(refDocType);
        rec.setReferenceDocumentNumber(refDocNo);
        rec.setSkuCode(skuCode);
        rec.setLpn(lpn);
        rec.setQuantity(round3(quantity));
        rec.setBillingUom(billingUom);
        rec.setAppliedUnitRate(unitRate);
        rec.setInternalUnitCost(costRate);
        rec.setGrossChargeAmount(grossCharge);
        rec.setInternalTotalCost(totalCost);
        rec.setGrossMarginAmount(round2(grossCharge - totalCost));
        rec.setCurrency(card.getCurrency() != null ? card.getCurrency() : "INR");
        rec.setPerformedByOperatorId(operatorId);
        rec.setBillingStatus("UNBILLED");
        rec.setMetadata(metadata);
        return rec;
    }

    private static class LineAccumulator {
        private final String activityType;
        private final String serviceSubCode;
        private final String description;
        private final String billingUom;
        private final double unitRate;
        private double qtySum = 0.0;
        private double amountSum = 0.0;
        private int recordCount = 0;

        LineAccumulator(String activityType, String serviceSubCode, String description, String billingUom, double unitRate) {
            this.activityType = activityType;
            this.serviceSubCode = serviceSubCode;
            this.description = description;
            this.billingUom = billingUom;
            this.unitRate = unitRate;
        }

        void add(double qty, double amount) {
            this.qtySum += qty;
            this.amountSum += amount;
            this.recordCount++;
        }
    }

    private double parseDouble(Object val) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    private String extractStr(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val) : "";
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}