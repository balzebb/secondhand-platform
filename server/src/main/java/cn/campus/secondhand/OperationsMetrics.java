package cn.campus.secondhand;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.fasterxml.jackson.annotation.JsonInclude;

final class OperationsMetrics {
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Summary(long paidOrders,long refundedOrders,BigDecimal refundRatePercent,long handledTickets,BigDecimal averageHandlingSeconds) {}
    static Summary summarize(long paidOrders,long refundedOrders,long handledTickets,BigDecimal totalHandlingSeconds){
        if(paidOrders<0||refundedOrders<0||refundedOrders>paidOrders||handledTickets<0||totalHandlingSeconds==null||totalHandlingSeconds.signum()<0||handledTickets==0&&totalHandlingSeconds.signum()!=0)throw new IllegalArgumentException("Invalid operations metric totals");
        return new Summary(paidOrders,refundedOrders,paidOrders==0?null:BigDecimal.valueOf(refundedOrders).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(paidOrders),2,RoundingMode.HALF_UP),handledTickets,handledTickets==0?null:totalHandlingSeconds.divide(BigDecimal.valueOf(handledTickets),2,RoundingMode.HALF_UP));
    }
}
