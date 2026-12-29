package com.example.bhpay.service;

import com.example.bhpay.model.Merchant;
import com.example.bhpay.model.Order;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MerchantIsolationTest {

    private BigDecimal sumPaidRevenue(Merchant merchant, List<Order> orders) {
        BigDecimal revenue = BigDecimal.ZERO;
        for (Order order : orders) {
            if (merchant.getId() != null
                    && order.getMerchant() != null
                    && merchant.getId().equals(order.getMerchant().getId())
                    && "PLACENO".equalsIgnoreCase(order.getStatus())) {
                revenue = revenue.add(order.getAmount());
            }
        }
        return revenue;
    }

    @Test
    void paidTotals_AreIsolatedPerMerchantAndExcludeNonPaidOrders() {
        Merchant merchantA = new Merchant("Bosanska Kahva d.o.o.", "4200000000011", "BA411990490000000011", new BigDecimal("2.50"), "Sarajevo");
        merchantA.setId(1L);

        Merchant merchantB = new Merchant("Planinski Med Igman", "4200000000022", "BA093380004800000022", new BigDecimal("2.20"), "Konjic");
        merchantB.setId(2L);

        Order paidA = new Order();
        paidA.setMerchant(merchantA);
        paidA.setAmount(new BigDecimal("20.00"));
        paidA.setStatus("PLACENO");

        Order pendingA = new Order();
        pendingA.setMerchant(merchantA);
        pendingA.setAmount(new BigDecimal("50.00"));
        pendingA.setStatus("NA_CEKANJU");

        Order declinedA = new Order();
        declinedA.setMerchant(merchantA);
        declinedA.setAmount(new BigDecimal("30.00"));
        declinedA.setStatus("ODBIJENO");

        Order paidB = new Order();
        paidB.setMerchant(merchantB);
        paidB.setAmount(new BigDecimal("100.00"));
        paidB.setStatus("PLACENO");

        List<Order> allOrders = List.of(paidA, pendingA, declinedA, paidB);

        BigDecimal revenueA = sumPaidRevenue(merchantA, allOrders);
        BigDecimal revenueB = sumPaidRevenue(merchantB, allOrders);

        assertEquals(new BigDecimal("20.00"), revenueA);
        assertEquals(new BigDecimal("0.50"), merchantA.calculateCommission(revenueA));
        assertEquals(new BigDecimal("19.50"), merchantA.calculateNetAmount(revenueA));

        assertEquals(new BigDecimal("100.00"), revenueB);
        assertEquals(new BigDecimal("2.20"), merchantB.calculateCommission(revenueB));
        assertEquals(new BigDecimal("97.80"), merchantB.calculateNetAmount(revenueB));
    }
}