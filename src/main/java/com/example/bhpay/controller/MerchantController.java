package com.example.bhpay.controller;

import com.example.bhpay.model.Merchant;
import com.example.bhpay.model.Order;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.MerchantRepository;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.service.ProductService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.List;

@Controller
public class MerchantController {

    private final MerchantRepository merchantRepository;
    private final OrderRepository orderRepository;
    private final ProductService productService;

    public MerchantController(
            MerchantRepository merchantRepository,
            OrderRepository orderRepository,
            ProductService productService) {
        this.merchantRepository = merchantRepository;
        this.orderRepository = orderRepository;
        this.productService = productService;
    }

    // Pronalazi trgovca povezanog s prijavljenim korisnikom
    private Merchant getCurrentMerchant(HttpSession session) {
        User user = (User) session.getAttribute("loggedUser");

        if (user == null || !"TRGOVAC".equals(user.getRole())) {
            return null;
        }

        return merchantRepository.findByUserId(user.getId())
                .orElse(null);
    }

    @GetMapping("/merchant/dashboard")
    public String dashboard(@RequestParam(required = false) String status,
                            HttpSession session,
                            Model model) {

        Merchant merchant = getCurrentMerchant(session);

        if (merchant == null) {
            return "redirect:/login";
        }

        List<Order> allMerchantOrders =
                orderRepository.findByMerchantIdOrderByIdDesc(merchant.getId());

        String normalizedStatus = (status == null || status.isBlank())
                ? "SVE"
                : status.trim().toUpperCase();

        List<Order> orders;
        switch (normalizedStatus) {
            case "PLACENO", "NA_CEKANJU", "OTKAZANO", "ODBIJENO" ->
                    orders = orderRepository.findByMerchantIdAndStatusOrderByIdDesc(
                            merchant.getId(), normalizedStatus);
            default -> {
                normalizedStatus = "SVE";
                orders = allMerchantOrders;
            }
        }

        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal commission = BigDecimal.ZERO;
        BigDecimal payout = BigDecimal.ZERO;

        for (Order order : allMerchantOrders) {
            if ("PLACENO".equalsIgnoreCase(order.getStatus())) {
                BigDecimal amount = order.getAmount();
                revenue = revenue.add(amount);
                commission = commission.add(merchant.calculateCommission(amount));
                payout = payout.add(merchant.calculateNetAmount(amount));
            }
        }

        model.addAttribute("merchant", merchant);
        model.addAttribute("orders", orders);
        model.addAttribute("selectedStatus", normalizedStatus);
        model.addAttribute("products",
                productService.getProductsByMerchant(merchant.getId()));

        model.addAttribute("revenue", revenue);
        model.addAttribute("commission", commission);
        model.addAttribute("payout", payout);

        return "merchant-dashboard";
    }

    @GetMapping("/merchant/products/new")
    public String newProductForm(HttpSession session, Model model) {

        Merchant merchant = getCurrentMerchant(session);

        if (merchant == null) {
            return "redirect:/login";
        }

        model.addAttribute("merchant", merchant);

        return "merchant-product-form";
    }

    @PostMapping("/merchant/products")
    public String addProduct(
            @RequestParam String name,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String category,
            @RequestParam BigDecimal price,
            HttpSession session,
            Model model) {

        Merchant merchant = getCurrentMerchant(session);

        if (merchant == null) {
            return "redirect:/login";
        }

        try {
            productService.addProductForMerchant(
                    merchant.getId(),
                    name,
                    description,
                    category,
                    price
            );

            return "redirect:/merchant/dashboard?productAdded=true";

        } catch (IllegalArgumentException e) {

            model.addAttribute("merchant", merchant);
            model.addAttribute("error", e.getMessage());
            model.addAttribute("name", name);
            model.addAttribute("description", description);
            model.addAttribute("category", category);
            model.addAttribute("price", price);

            return "merchant-product-form";
        }
    }
}
