package com.example.bhpay.controller;

import com.example.bhpay.model.Order;
import com.example.bhpay.model.PaymentTransaction;
import com.example.bhpay.model.TransactionStatus;
import com.example.bhpay.model.User;
import com.example.bhpay.service.OrderService;
import com.example.bhpay.service.PaymentGatewayService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Controller
@RequestMapping("/gateway")
public class PaymentGatewayController {

    private final PaymentGatewayService gatewayService;
    private final OrderService orderService;

    public PaymentGatewayController(PaymentGatewayService gatewayService, OrderService orderService) {
        this.gatewayService = gatewayService;
        this.orderService = orderService;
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
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return "redirect:/payment-success/" + orderId;
        }
        model.addAttribute("tx", tx);
        model.addAttribute("order", tx.getOrder());
        model.addAttribute("loggedUser", loggedUser);
        return "payment-gateway";
    }

    @PostMapping("/submit-card")
    public String submitCard(@RequestParam String txRef,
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
            PaymentTransaction tx = gatewayService.submitCardDetails(
                    txRef, cardHolderName, cardNumber, expiryDate, cvv);

            if (tx.getStatus() == TransactionStatus.PENDING && gatewayService.requiresThreeDSecure(tx)) {
                return "redirect:/gateway/3ds/" + tx.getTransactionReference();
            }

            if (tx.getStatus() == TransactionStatus.DECLINED) {
                return "redirect:/gateway/declined/" + tx.getTransactionReference();
            }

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
                return "redirect:/gateway/declined/" + tx.getTransactionReference();
            }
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