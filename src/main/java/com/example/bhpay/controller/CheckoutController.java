package com.example.bhpay.controller;

import com.example.bhpay.config.RoleGuard;
import com.example.bhpay.model.Address;
import com.example.bhpay.model.Order;
import com.example.bhpay.model.PaymentTransaction;
import com.example.bhpay.model.Product;
import com.example.bhpay.model.ShoppingCart;
import com.example.bhpay.model.TransactionStatus;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.AddressRepository;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.repository.PaymentTransactionRepository;
import com.example.bhpay.service.OrderService;
import com.example.bhpay.service.ProductService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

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
    private final AddressRepository addressRepository;

    public CheckoutController(OrderService orderService,
                              ProductService productService,
                              PaymentTransactionRepository transactionRepository,
                              OrderRepository orderRepository,
                              AddressRepository addressRepository) {
        this.orderService = orderService;
        this.productService = productService;
        this.transactionRepository = transactionRepository;
        this.orderRepository = orderRepository;
        this.addressRepository = addressRepository;
    }

    private User getLoggedUser(HttpSession session) {
        return RoleGuard.getLoggedUser(session);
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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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

        List<Address> addresses = addressRepository.findByUserId(loggedUser.getId());
        Address defaultAddress = addresses.stream()
                .filter(Address::isDefaultAddress)
                .findFirst()
                .orElse(addresses.isEmpty() ? null : addresses.get(0));

        model.addAttribute("product", product);
        model.addAttribute("checkoutAmount", checkoutAmount);
        model.addAttribute("cart", cart);
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("defaultName", loggedUser.getFullName() != null ? loggedUser.getFullName() : "");
        model.addAttribute("defaultEmail", loggedUser.getEmail() != null ? loggedUser.getEmail() : "");
        model.addAttribute("defaultPhone", loggedUser.getPhone() != null ? loggedUser.getPhone() : "");
        model.addAttribute("addresses", addresses);
        model.addAttribute("defaultAddress", defaultAddress);
        return "checkout";
    }

    @PostMapping("/process-payment")
    public String processPayment(@RequestParam Long productId,
                                 @RequestParam String customerName,
                                 @RequestParam String customerEmail,
                                 @RequestParam(required = false) String customerPhone,
                                 @RequestParam(required = false) Long selectedAddressId,
                                 @RequestParam(required = false) String addressLabel,
                                 @RequestParam(required = false) String shippingStreet,
                                 @RequestParam(required = false) String shippingCity,
                                 @RequestParam(required = false) String shippingPostalCode,
                                 @RequestParam(defaultValue = "false") boolean saveNewAddress,
                                 HttpSession session,
                                 RedirectAttributes redirectAttributes) {
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se da biste nastavili kupovinu");
        }

        String nameClean = customerName != null ? customerName.trim() : "";
        String emailClean = customerEmail != null ? customerEmail.trim() : "";
        String phoneClean = customerPhone != null ? customerPhone.trim() : "";
        String street = shippingStreet != null ? shippingStreet.trim() : "";
        String city = shippingCity != null ? shippingCity.trim() : "";
        String postal = shippingPostalCode != null ? shippingPostalCode.trim() : "";

        if (nameClean.length() < 2) {
            return redirectCheckoutError(redirectAttributes, productId,
                    "Unesite ime i prezime kupca (najmanje 2 karaktera).",
                    nameClean, emailClean, phoneClean, selectedAddressId, addressLabel, street, city, postal, saveNewAddress);
        }
        if (emailClean.isEmpty() || !emailClean.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            return redirectCheckoutError(redirectAttributes, productId,
                    "Unesite ispravnu email adresu.",
                    nameClean, emailClean, phoneClean, selectedAddressId, addressLabel, street, city, postal, saveNewAddress);
        }
        if (!phoneClean.isEmpty() && !phoneClean.matches("^[+0-9 ()\\-]{6,25}$")) {
            return redirectCheckoutError(redirectAttributes, productId,
                    "Unesite ispravan broj telefona.",
                    nameClean, emailClean, phoneClean, selectedAddressId, addressLabel, street, city, postal, saveNewAddress);
        }

        String finalAddressText;
        if (selectedAddressId != null) {
            Address chosen = addressRepository.findByIdAndUserId(selectedAddressId, loggedUser.getId()).orElse(null);
            if (chosen == null) {
                return redirectCheckoutError(redirectAttributes, productId,
                        "Izabrana adresa nije pronađena.",
                        nameClean, emailClean, phoneClean, null, addressLabel, street, city, postal, saveNewAddress);
            }
            finalAddressText = chosen.getFormattedAddress();
        } else {
            if (street.isEmpty() || city.isEmpty()) {
                return redirectCheckoutError(redirectAttributes, productId,
                        "Izaberite sačuvanu adresu ili unesite ulicu i grad.",
                        nameClean, emailClean, phoneClean, null, addressLabel, street, city, postal, saveNewAddress);
            }
            finalAddressText = (street + ", " + (postal.isEmpty() ? "71000" : postal) + " " + city)
                    .replaceAll("^,\\s*|\\s*,\\s*$", "");

            if (saveNewAddress) {
                List<Address> existing = addressRepository.findByUserId(loggedUser.getId());
                Address newAddress = new Address(
                        loggedUser,
                        (addressLabel == null || addressLabel.trim().isEmpty()) ? "Dostava" : addressLabel.trim(),
                        street,
                        city,
                        postal.isEmpty() ? "71000" : postal,
                        existing.isEmpty()
                );
                addressRepository.save(newAddress);
            }
        }

        String defaultPaymentLabel = "Kartica";

        session.setAttribute("checkoutShippingAddress", finalAddressText);
        session.setAttribute("checkoutCustomerPhone", phoneClean);

        ShoppingCart cart = getOrCreateCart(session, loggedUser);

        if (cart.getItems().isEmpty()) {
            Order singleOrder = orderService.createOrder(productId, nameClean, emailClean);
            singleOrder.setCustomer(loggedUser);
            singleOrder.setCustomerPhone(phoneClean);
            singleOrder.setShippingAddress(finalAddressText);
            singleOrder.setPaymentMethod(defaultPaymentLabel);
            orderRepository.save(singleOrder);
            session.setAttribute("checkoutBatchOrderIds", List.of(singleOrder.getId()));
            session.setAttribute("checkoutItemsSnapshot", List.of(
                    singleOrder.getProductName() + " (" + singleOrder.getMerchant().getName() + ") — " + singleOrder.getAmount() + " KM"
            ));
            session.setAttribute("checkoutMerchantLabel", singleOrder.getMerchant().getName());
            return "redirect:/gateway/pay/" + singleOrder.getId();
        }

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
            Order merchantOrder = orderService.createOrder(firstItem.getProduct().getId(), nameClean, emailClean);

            BigDecimal merchantSubtotal = merchantItems.stream()
                    .map(ShoppingCart.CartItem::getSubtotal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            String merchantItemsSummary = merchantItems.stream()
                    .map(i -> i.getProduct().getName() + " (x" + i.getQuantity() + ")")
                    .collect(Collectors.joining(", "));

            merchantOrder.setAmount(merchantSubtotal);
            merchantOrder.setProductName(merchantItemsSummary);
            merchantOrder.setCustomer(loggedUser);
            merchantOrder.setCustomerPhone(phoneClean);
            merchantOrder.setShippingAddress(finalAddressText);
            merchantOrder.setPaymentMethod(defaultPaymentLabel);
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

    private String redirectCheckoutError(RedirectAttributes redirectAttributes,
                                         Long productId,
                                         String message,
                                         String name,
                                         String email,
                                         String phone,
                                         Long selectedAddressId,
                                         String addressLabel,
                                         String street,
                                         String city,
                                         String postal,
                                         boolean saveNewAddress) {
        redirectAttributes.addFlashAttribute("errorMessage", message);
        redirectAttributes.addFlashAttribute("checkoutName", name);
        redirectAttributes.addFlashAttribute("checkoutEmail", email);
        redirectAttributes.addFlashAttribute("checkoutPhone", phone);
        redirectAttributes.addFlashAttribute("checkoutSelectedAddressId", selectedAddressId);
        redirectAttributes.addFlashAttribute("checkoutAddressLabel", addressLabel);
        redirectAttributes.addFlashAttribute("checkoutStreet", street);
        redirectAttributes.addFlashAttribute("checkoutPostalCode", postal);
        redirectAttributes.addFlashAttribute("checkoutCity", city);
        redirectAttributes.addFlashAttribute("checkoutSaveNewAddress", saveNewAddress);
        return "redirect:/checkout?productId=" + productId;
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
        if (tx != null && tx.getStatus() == TransactionStatus.APPROVED) {
            String paymentLabel = "Kartica";
            if ("PAYPAL".equalsIgnoreCase(tx.getPaymentProvider())) {
                paymentLabel = "PayPal";
            } else if (tx.getCardDetails() != null) {
                String brand = tx.getCardDetails().getCardBrand() != null ? tx.getCardDetails().getCardBrand() : "Kartica";
                String masked = tx.getCardDetails().getMaskedCardNumber();
                paymentLabel = (masked != null && !masked.isBlank()) ? brand + " (" + masked + ")" : brand;
            }
            if (!paymentLabel.equals(order.getPaymentMethod())) {
                order.setPaymentMethod(paymentLabel);
                orderRepository.save(order);
            }
        }

        model.addAttribute("order", order);
        model.addAttribute("tx", tx);
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("batchItems", session.getAttribute("checkoutItemsSnapshot"));
        model.addAttribute("merchantLabel", session.getAttribute("checkoutMerchantLabel"));
        model.addAttribute("shippingAddress", order.getShippingAddress() != null && !order.getShippingAddress().isBlank()
                ? order.getShippingAddress()
                : session.getAttribute("checkoutShippingAddress"));
        return "success";
    }

    @GetMapping("/admin/orders")
    public String adminOrders(HttpSession session, Model model) {
        User loggedUser = getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLoginWithMessage("Prijavite se kao trgovac da biste pristupili narudžbama");
        }
        if (!RoleGuard.isMerchant(loggedUser) && !RoleGuard.isAdmin(loggedUser)) {
            return "redirect:/";
        }
        model.addAttribute("orders", orderService.getAllOrders());
        model.addAttribute("loggedUser", loggedUser);
        return "admin-orders";
    }

    @GetMapping("/my-orders")
    public String myOrders(HttpSession session, Model model) {
        String redirect = RoleGuard.blockMerchantFromBuyerPages(session);
        if (redirect != null) {
            return redirect;
        }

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