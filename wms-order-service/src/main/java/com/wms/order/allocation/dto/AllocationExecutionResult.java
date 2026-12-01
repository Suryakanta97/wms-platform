package com.wms.order.allocation.dto;

import com.wms.order.allocation.model.OrderAllocation;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AllocationExecutionResult {
    private String orderNumber;
    private String orderStatus;
    private String strategyUsed;
    private String appliedRuleName;
    private double totalRequestedQty;
    private double totalAllocatedQty;
    private double totalBackorderedQty;
    private List<OrderAllocation> allocations;
    private List<String> shortageMessages;
}