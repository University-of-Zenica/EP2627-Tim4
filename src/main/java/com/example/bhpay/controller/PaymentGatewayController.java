package com.example.bhpay.controller;

import com.example.bhpay.model.Order;
import com.example.bhpay.model.PaymentTransaction;
import com.example.bhpay.model.TransactionStatus;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.repository.PaymentTransactionRepository;
import com.example.bhpay.service.OrderService;
import com.example.bhpay.service.PayPalSandboxService;
import com.example.bhpay.service.PaymentGatewayService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Controller
@RequestMapping("/gateway")
public class PaymentGatewayController {

    private static final BigDecimal EUR_EXCHANGE_RATE = new BigDecimal("1.95583");

    private final PaymentGatewayService gatewayService;
    private final PayPalSandboxService payPalSandboxService;
    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final PaymentTransactionRepository transactionRepository;

    public PaymentGatewayController(PaymentGatewayService gatewayService,
                                    PayPalSandboxService payPalSandboxService,
                                    OrderService orderService,
                                    OrderRepository orderRepository,
                                    PaymentTransactionRepository transactionRepository) {
        this.gatewayService = gatewayService;
        this.payPalSandboxService = payPalSandboxService;
        this.orderService = orderService;
        this.orderRepository = orderRepository;
        this.transactionRepository = transactionRepository;
    }

    private User getLoggedUser(HttpSession session) {
        return (User) session.getAttribute("loggedUser");
    }

    private String redirectToLogin(String msg) {
        return "redirect:/login?message=" + URLEncoder.encode(msg, StandardCharsets.UTF_8);
    }

    private boolean isOrderOwnedByUser(Order order, User user) {
        if (order == null || user == null) return false;
        if (order.getCustomer() == null) return true;
        return order.getCustomer().getId().equals(user.getId());
    }

    @SuppressWarnings("unchecked")
    private void syncBatchOrdersStatus(HttpSession session, Order primaryOrder, String targetStatus, String paymentMethod) {
        List<Long> batchIds = (List<Long>) session.getAttribute("checkoutBatchOrderIds");
        if (batchIds == null || batchIds.isEmpty()) {
            return;
        }
        for (Long id : batchIds) {
            if (!id.equals(primaryOrder.getId())) {
                Order sibling = orderService.getOrderById(id);
                if (sibling != null) {
                    sibling.setStatus(targetStatus);
                    if (paymentMethod != null) {
                        sibling.setPaymentMethod(paymentMethod);
                    }
                    orderRepository.save(sibling);
                }
            }
        }
    }

    @GetMapping("/pay/{orderId}")
    public String showPaymentForm(@PathVariable Long orderId, HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste izvršili plaćanje");
        }

        Order order = orderService.getOrderById(orderId);
        if (!isOrderOwnedByUser(order, loggedUser)) {
            return "redirect:/";
        }

        PaymentTransaction tx = gatewayService.initiateTransaction(orderId);

        BigDecimal batchTotal = (BigDecimal) session.getAttribute("checkoutBatchTotalAmount");
        if (batchTotal != null && batchTotal.compareTo(tx.getAmountBam()) > 0 && tx.getStatus() == TransactionStatus.PENDING) {
            tx.setAmountBam(batchTotal.setScale(2, RoundingMode.HALF_UP));
            tx.setAmountEur(batchTotal.divide(EUR_EXCHANGE_RATE, 2, RoundingMode.HALF_UP));
            tx = transactionRepository.save(tx);
        }

        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return "redirect:/payment-success/" + orderId;
        }
        model.addAttribute("tx", tx);
        model.addAttribute("order", tx.getOrder());
        model.addAttribute("netAmountBam", gatewayService.calculateNetAmount(tx.getAmountBam()));
        model.addAttribute("vatAmountBam", gatewayService.calculateVatAmount(tx.getAmountBam()));
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("paypalConfigured", payPalSandboxService.isConfigured());
        model.addAttribute("batchItems", session.getAttribute("checkoutItemsSnapshot"));
        model.addAttribute("merchantLabel", session.getAttribute("checkoutMerchantLabel"));
        return "payment-gateway";
    }

    @PostMapping("/paypal/create")
    public String startPayPalPayment(@RequestParam String txRef,
                                     HttpSession session,
                                     RedirectAttributes redirectAttributes) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste izvršili plaćanje");
        }

        PaymentTransaction tx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(tx.getOrder(), loggedUser)) {
            return "redirect:/";
        }

        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return "redirect:/payment-success/" + tx.getOrder().getId();
        }

        try {
            PayPalSandboxService.PayPalOrderResponse ppOrder = payPalSandboxService.createSandboxOrder(
                    tx.getTransactionReference(),
                    tx.getIdempotencyKey(),
                    tx.getAmountEur(),
                    "BHPay narudžba #" + tx.getOrder().getId()
            );
            gatewayService.recordPayPalOrderCreated(txRef, ppOrder.paypalOrderId());
            return "redirect:" + ppOrder.approvalUrl();
        } catch (IllegalStateException | IllegalArgumentException e) {
            gatewayService.recordPayPalError(txRef, e.getMessage());
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/gateway/pay/" + tx.getOrder().getId();
        }
    }

    @GetMapping("/paypal/capture")
    public String capturePayPalPayment(@RequestParam String txRef,
                                       @RequestParam(name = "token", required = false) String paypalToken,
                                       HttpSession session,
                                       RedirectAttributes redirectAttributes) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste završili PayPal plaćanje");
        }

        PaymentTransaction tx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(tx.getOrder(), loggedUser)) {
            return "redirect:/";
        }

        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return "redirect:/payment-success/" + tx.getOrder().getId();
        }

        String effectivePaypalOrderId = (paypalToken != null && !paypalToken.isBlank())
                ? paypalToken
                : tx.getPaypalOrderId();

        if (effectivePaypalOrderId == null || effectivePaypalOrderId.isBlank()) {
            String msg = "Nedostaje identifikator PayPal narudžbe.";
            gatewayService.recordPayPalError(txRef, msg);
            redirectAttributes.addFlashAttribute("error", msg);
            return "redirect:/gateway/pay/" + tx.getOrder().getId();
        }

        try {
            PayPalSandboxService.PayPalCaptureResponse capture = payPalSandboxService.captureSandboxOrder(
                    effectivePaypalOrderId,
                    tx.getIdempotencyKey()
            );
            PaymentTransaction updated = gatewayService.completePayPalPayment(
                    txRef,
                    capture.paypalOrderId(),
                    capture.captureId(),
                    capture.status()
            );

            if (updated.getStatus() == TransactionStatus.APPROVED) {
                syncBatchOrdersStatus(session, updated.getOrder(), "PLACENO", "PayPal Sandbox");
                return "redirect:/payment-success/" + updated.getOrder().getId();
            }

            syncBatchOrdersStatus(session, updated.getOrder(), "ODBIJENO", "PayPal Sandbox");
            return "redirect:/gateway/declined/" + updated.getTransactionReference();
        } catch (IllegalStateException | IllegalArgumentException e) {
            gatewayService.recordPayPalError(txRef, e.getMessage());
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/gateway/pay/" + tx.getOrder().getId();
        }
    }

    @GetMapping("/paypal/cancel")
    public String cancelPayPalPayment(@RequestParam String txRef,
                                      HttpSession session,
                                      RedirectAttributes redirectAttributes) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se za pregled narudžbe");
        }

        PaymentTransaction tx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(tx.getOrder(), loggedUser)) {
            return "redirect:/";
        }

        PaymentTransaction cancelled = gatewayService.cancelTransaction(
                txRef,
                "Kupac je otkazao plaćanje na PayPal Sandbox stranici."
        );
        syncBatchOrdersStatus(session, cancelled.getOrder(), "OTKAZANO", "PayPal Sandbox");
        redirectAttributes.addFlashAttribute("error", "Plaćanje putem PayPal-a je otkazano. Narudžba nije naplaćena.");
        return "redirect:/gateway/pay/" + cancelled.getOrder().getId();
    }

    @PostMapping("/submit-card")
    public String submitCard(@RequestParam String txRef,
                             @RequestParam(required = false) String idempotencyKey,
                             @RequestParam String cardHolderName,
                             @RequestParam String cardNumber,
                             @RequestParam String expiryDate,
                             @RequestParam String cvv,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste izvršili plaćanje");
        }

        PaymentTransaction existingTx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(existingTx.getOrder(), loggedUser)) {
            return "redirect:/";
        }

        try {
            PaymentTransaction tx = gatewayService.submitCardDetailsIdempotent(
                    txRef, idempotencyKey, cardHolderName, cardNumber, expiryDate, cvv);

            if (tx.getStatus() == TransactionStatus.PENDING && gatewayService.requiresThreeDSecure(tx)) {
                return "redirect:/gateway/3ds/" + tx.getTransactionReference();
            }

            if (tx.getStatus() == TransactionStatus.DECLINED) {
                syncBatchOrdersStatus(session, tx.getOrder(), "ODBIJENO", null);
                return "redirect:/gateway/declined/" + tx.getTransactionReference();
            }

            syncBatchOrdersStatus(session, tx.getOrder(), "PLACENO", null);
            return "redirect:/payment-success/" + tx.getOrder().getId();

        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/gateway/pay/" + existingTx.getOrder().getId();
        }
    }

    @GetMapping("/3ds/{txRef}")
    public String showThreeDSecure(@PathVariable String txRef, HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste nastavili 3D Secure provjeru");
        }

        PaymentTransaction tx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(tx.getOrder(), loggedUser)) {
            return "redirect:/";
        }
        if (tx.getCardDetails() == null) {
            return "redirect:/gateway/pay/" + tx.getOrder().getId();
        }
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return "redirect:/payment-success/" + tx.getOrder().getId();
        }
        if (tx.getStatus() == TransactionStatus.DECLINED) {
            return "redirect:/gateway/declined/" + txRef;
        }
        model.addAttribute("tx", tx);
        model.addAttribute("order", tx.getOrder());
        model.addAttribute("loggedUser", loggedUser);
        return "payment-3ds";
    }

    @PostMapping("/3ds/verify")
    public String verifyThreeDSecure(@RequestParam String txRef,
                                     @RequestParam String otpCode,
                                     HttpSession session,
                                     RedirectAttributes redirectAttributes) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste nastavili 3D Secure provjeru");
        }

        PaymentTransaction existingTx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(existingTx.getOrder(), loggedUser)) {
            return "redirect:/";
        }

        try {
            PaymentTransaction tx = gatewayService.verifyThreeDSecure(txRef, otpCode);
            if (tx.getStatus() == TransactionStatus.DECLINED) {
                syncBatchOrdersStatus(session, tx.getOrder(), "ODBIJENO", null);
                return "redirect:/gateway/declined/" + tx.getTransactionReference();
            }
            syncBatchOrdersStatus(session, tx.getOrder(), "PLACENO", null);
            return "redirect:/payment-success/" + tx.getOrder().getId();
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/gateway/3ds/" + txRef;
        }
    }

    @GetMapping("/declined/{txRef}")
    public String showDeclined(@PathVariable String txRef, HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se za pregled transakcije");
        }

        PaymentTransaction tx = gatewayService.getByReference(txRef);
        if (!isOrderOwnedByUser(tx.getOrder(), loggedUser)) {
            return "redirect:/";
        }
        model.addAttribute("tx", tx);
        model.addAttribute("order", tx.getOrder());
        model.addAttribute("loggedUser", loggedUser);
        return "payment-declined";
    }
}