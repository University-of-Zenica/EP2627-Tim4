package com.example.bhpay.controller;

import com.example.bhpay.model.Order;
import com.example.bhpay.model.PaymentTransaction;
import com.example.bhpay.model.Product;
import com.example.bhpay.model.ShoppingCart;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.repository.PaymentTransactionRepository;
import com.example.bhpay.service.OrderService;
import com.example.bhpay.service.ProductService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
public class CheckoutController {

    private final OrderService orderService;
    private final ProductService productService;
    private final PaymentTransactionRepository transactionRepository;
    private final OrderRepository orderRepository;

    public CheckoutController(OrderService orderService,
                              ProductService productService,
                              PaymentTransactionRepository transactionRepository,
                              OrderRepository orderRepository) {
        this.orderService = orderService;
        this.productService = productService;
        this.transactionRepository = transactionRepository;
        this.orderRepository = orderRepository;
    }

    private User getLoggedUser(HttpSession session) {
        return (User) session.getAttribute("loggedUser");
    }

    private String redirectToLoginWithMessage(String msg) {
        String encoded = URLEncoder.encode(msg, StandardCharsets.UTF_8);
        return "redirect:/login?message=" + encoded;
    }

    private ShoppingCart getOrCreateCart(HttpSession session, User user) {
        ShoppingCart cart = (ShoppingCart) session.getAttribute("cart");
        if (cart == null || !user.getId().equals(cart.getOwnerUserId())) {
            cart = new ShoppingCart(user.getId());
            session.setAttribute("cart", cart);
        }
        return cart;
    }

    @GetMapping("/")
    public String home(@RequestParam(required = false) String q, HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        model.addAttribute("products", productService.searchProducts(q));
        model.addAttribute("searchQuery", q != null ? q : "");
        model.addAttribute("loggedUser", loggedUser);
        if (loggedUser != null) {
            model.addAttribute("cartCount", getOrCreateCart(session, loggedUser).getTotalCount());
        } else {
            model.addAttribute("cartCount", 0);
        }
        return "index";
    }

    @PostMapping("/cart/add")
    public String addToCart(@RequestParam Long productId, HttpSession session) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        Product product = productService.getProductById(productId);
        if (product != null) {
            ShoppingCart cart = getOrCreateCart(session, loggedUser);
            cart.addProduct(product);
        }
        return "redirect:/cart";
    }

    @PostMapping("/cart/update")
    public String updateCartQuantity(@RequestParam Long productId,
                                     @RequestParam int quantity,
                                     HttpSession session) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);
        cart.updateQuantity(productId, quantity);
        return "redirect:/cart";
    }

    @PostMapping("/cart/remove")
    public String removeFromCart(@RequestParam Long productId, HttpSession session) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);
        cart.removeProduct(productId);
        return "redirect:/cart";
    }

    @GetMapping("/cart")
    public String viewCart(HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);
        model.addAttribute("cart", cart);
        model.addAttribute("loggedUser", loggedUser);
        return "cart";
    }

    @GetMapping("/checkout")
    public String checkoutPage(@RequestParam(required = false) Long productId,
                               HttpSession session,
                               Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);
        Product product = null;

        if (productId != null) {
            product = productService.getProductById(productId);
            if (product == null) {
                return "redirect:/";
            }
        } else if (!cart.getItems().isEmpty()) {
            product = cart.getItems().get(0).getProduct();
        } else {
            return "redirect:/";
        }

        BigDecimal checkoutAmount = !cart.getItems().isEmpty()
                ? cart.getTotalAmount()
                : product.getPrice();

        model.addAttribute("product", product);
        model.addAttribute("checkoutAmount", checkoutAmount);
        model.addAttribute("cart", cart);
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("defaultName", loggedUser.getFullName() != null ? loggedUser.getFullName() : "");
        model.addAttribute("defaultEmail", loggedUser.getEmail() != null ? loggedUser.getEmail() : "");
        return "checkout";
    }

    @PostMapping("/process-payment")
    public String processPayment(@RequestParam Long productId,
                                 @RequestParam String customerName,
                                 @RequestParam String customerEmail,
                                 HttpSession session) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);

        if (cart.getItems().isEmpty()) {
            Order singleOrder = orderService.createOrder(productId, customerName, customerEmail);
            singleOrder.setCustomer(loggedUser);
            orderRepository.save(singleOrder);
            session.setAttribute("checkoutBatchOrderIds", List.of(singleOrder.getId()));
            session.setAttribute("checkoutItemsSnapshot", List.of(
                    singleOrder.getProductName() + " (" + singleOrder.getMerchant().getName() + ") — " + singleOrder.getAmount() + " KM"
            ));
            session.setAttribute("checkoutMerchantLabel", singleOrder.getMerchant().getName());
            return "redirect:/gateway/pay/" + singleOrder.getId();
        }

        // Grupisanje stavki iz korpe po trgovcu (svaki trgovac dobija svoju narudžbu i svoju zaradu)
        Map<Long, List<ShoppingCart.CartItem>> itemsByMerchant = new LinkedHashMap<>();
        for (ShoppingCart.CartItem item : cart.getItems()) {
            Long merchantId = item.getProduct().getMerchant().getId();
            itemsByMerchant.computeIfAbsent(merchantId, k -> new ArrayList<>()).add(item);
        }

        List<Order> createdOrders = new ArrayList<>();
        List<String> itemsSnapshot = new ArrayList<>();

        for (ShoppingCart.CartItem item : cart.getItems()) {
            itemsSnapshot.add(
                    item.getProduct().getName() + " x" + item.getQuantity()
                            + " (" + item.getProduct().getMerchant().getName() + ") — " + item.getSubtotal() + " KM"
            );
        }

        for (List<ShoppingCart.CartItem> merchantItems : itemsByMerchant.values()) {
            ShoppingCart.CartItem firstItem = merchantItems.get(0);
            Order merchantOrder = orderService.createOrder(firstItem.getProduct().getId(), customerName, customerEmail);

            BigDecimal merchantSubtotal = merchantItems.stream()
                    .map(ShoppingCart.CartItem::getSubtotal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            String merchantItemsSummary = merchantItems.stream()
                    .map(i -> i.getProduct().getName() + " (x" + i.getQuantity() + ")")
                    .collect(Collectors.joining(", "));

            merchantOrder.setAmount(merchantSubtotal);
            merchantOrder.setProductName(merchantItemsSummary);
            merchantOrder.setCustomer(loggedUser);
            createdOrders.add(orderRepository.save(merchantOrder));
        }

        Order primaryOrder = createdOrders.get(0);
        List<Long> batchOrderIds = createdOrders.stream().map(Order::getId).toList();
        String merchantLabel = createdOrders.stream()
                .map(o -> o.getMerchant().getName())
                .distinct()
                .collect(Collectors.joining(", "));

        session.setAttribute("checkoutBatchOrderIds", batchOrderIds);
        session.setAttribute("checkoutBatchTotalAmount", cart.getTotalAmount());
        session.setAttribute("checkoutItemsSnapshot", itemsSnapshot);
        session.setAttribute("checkoutMerchantLabel", merchantLabel);

        cart.clear();

        return "redirect:/gateway/pay/" + primaryOrder.getId();
    }

    @GetMapping("/payment-success/{id}")
    public String paymentSuccess(@PathVariable Long id, HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se za pregled potvrde plaćanja");
        }

        Order order = orderService.getOrderById(id);
        if (order == null || (order.getCustomer() != null && !order.getCustomer().getId().equals(loggedUser.getId()))) {
            return "redirect:/";
        }
        if (!"PLACENO".equals(order.getStatus())) {
            return "redirect:/gateway/pay/" + id;
        }
        PaymentTransaction tx = transactionRepository.findByOrderId(id).orElse(null);
        model.addAttribute("order", order);
        model.addAttribute("tx", tx);
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("batchItems", session.getAttribute("checkoutItemsSnapshot"));
        model.addAttribute("merchantLabel", session.getAttribute("checkoutMerchantLabel"));
        return "success";
    }

    @GetMapping("/admin/orders")
    public String adminOrders(HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se kao trgovac da biste pristupili narudžbama");
        }
        if (!"TRGOVAC".equals(loggedUser.getRole())) {
            return "redirect:/";
        }
        model.addAttribute("orders", orderService.getAllOrders());
        model.addAttribute("loggedUser", loggedUser);
        return "admin-orders";
    }

    @GetMapping("/my-orders")
    public String myOrders(HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste vidjeli svoje narudžbe");
        }

        ShoppingCart cart = getOrCreateCart(session, loggedUser);
        model.addAttribute("orders", orderService.getOrdersByCustomerId(loggedUser.getId()));
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("cartCount", cart.getTotalCount());
        return "myorders";
    }
}