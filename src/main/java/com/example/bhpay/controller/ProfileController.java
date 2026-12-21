package com.example.bhpay.controller;

import com.example.bhpay.config.RoleGuard;
import com.example.bhpay.model.Address;
import com.example.bhpay.model.CardDetails;
import com.example.bhpay.model.ShoppingCart;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.AddressRepository;
import com.example.bhpay.repository.CardDetailsRepository;
import com.example.bhpay.repository.UserRepository;
import com.example.bhpay.service.OrderService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

@Controller
public class ProfileController {

    private final UserRepository userRepository;
    private final AddressRepository addressRepository;
    private final CardDetailsRepository cardDetailsRepository;
    private final OrderService orderService;

    public ProfileController(UserRepository userRepository,
                             AddressRepository addressRepository,
                             CardDetailsRepository cardDetailsRepository,
                             OrderService orderService) {
        this.userRepository = userRepository;
        this.addressRepository = addressRepository;
        this.cardDetailsRepository = cardDetailsRepository;
        this.orderService = orderService;
    }

    private String redirectToLogin(String msg) {
        return "redirect:/login?message=" + URLEncoder.encode(msg, StandardCharsets.UTF_8);
    }

    @GetMapping("/profile")
    public String profilePage(HttpSession session, Model model) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste vidjeli svoj profil");
        }

        User freshUser = userRepository.findById(loggedUser.getId()).orElse(loggedUser);
        session.setAttribute("loggedUser", freshUser);

        ShoppingCart cart = (ShoppingCart) session.getAttribute("cart");
        int cartCount = (cart != null && freshUser.getId().equals(cart.getOwnerUserId()))
                ? cart.getTotalCount()
                : 0;

        List<Address> addresses = addressRepository.findByUserId(freshUser.getId());
        List<CardDetails> cards = freshUser.getFullName() != null
                ? cardDetailsRepository.findByCardHolderNameIgnoreCase(freshUser.getFullName().trim())
                : List.of();

        model.addAttribute("user", freshUser);
        model.addAttribute("loggedUser", freshUser);
        model.addAttribute("cartCount", cartCount);
        model.addAttribute("addresses", addresses);
        model.addAttribute("cards", cards);
        model.addAttribute("orders", orderService.getOrdersByCustomerId(freshUser.getId()));
        return "profile";
    }

    @PostMapping("/profile/phone")
    public String updatePhone(@RequestParam String phone, HttpSession session) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste ažurirali profil");
        }

        userRepository.findById(loggedUser.getId()).ifPresent(user -> {
            user.setPhone(phone.trim());
            userRepository.save(user);
            session.setAttribute("loggedUser", user);
        });
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses")
    public String addAddress(@RequestParam String label,
                             @RequestParam String street,
                             @RequestParam String city,
                             @RequestParam String postalCode,
                             @RequestParam(defaultValue = "false") boolean defaultAddress,
                             HttpSession session) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste dodali adresu");
        }

        User freshUser = userRepository.findById(loggedUser.getId()).orElse(loggedUser);
        List<Address> existing = addressRepository.findByUserId(freshUser.getId());

        if (defaultAddress || existing.isEmpty()) {
            for (Address addr : existing) {
                addr.setDefaultAddress(false);
            }
            addressRepository.saveAll(existing);
        }

        Address newAddress = new Address(
                freshUser,
                label.trim().isEmpty() ? "Dostava" : label.trim(),
                street.trim(),
                city.trim(),
                postalCode.trim(),
                defaultAddress || existing.isEmpty()
        );
        addressRepository.save(newAddress);
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses/{id}/default")
    public String setDefaultAddress(@PathVariable Long id, HttpSession session) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se");
        }

        Optional<Address> targetOpt = addressRepository.findByIdAndUserId(id, loggedUser.getId());
        if (targetOpt.isPresent()) {
            List<Address> all = addressRepository.findByUserId(loggedUser.getId());
            for (Address addr : all) {
                addr.setDefaultAddress(addr.getId().equals(id));
            }
            addressRepository.saveAll(all);
        }
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses/{id}/delete")
    public String deleteAddress(@PathVariable Long id, HttpSession session) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se");
        }

        addressRepository.findByIdAndUserId(id, loggedUser.getId())
                .ifPresent(addressRepository::delete);
        return "redirect:/profile";
    }
}