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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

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
    public String updatePhone(@RequestParam(required = false) String phone,
                              HttpSession session,
                              RedirectAttributes redirectAttributes) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste ažurirali profil");
        }

        String cleaned = phone != null ? phone.trim() : "";
        if (!cleaned.isEmpty() && !cleaned.matches("^[+0-9\\s()-]{6,25}$")) {
            redirectAttributes.addFlashAttribute("profileError", "Unesite ispravan broj telefona (npr. +387 61 000 000).");
            return "redirect:/profile";
        }

        userRepository.findById(loggedUser.getId()).ifPresent(user -> {
            user.setPhone(cleaned.isEmpty() ? null : cleaned);
            userRepository.save(user);
            session.setAttribute("loggedUser", user);
        });
        redirectAttributes.addFlashAttribute("profileSuccess", "Broj telefona je sačuvan.");
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses")
    public String addAddress(@RequestParam(required = false) String label,
                             @RequestParam(required = false) String street,
                             @RequestParam(required = false) String city,
                             @RequestParam(required = false) String postalCode,
                             @RequestParam(defaultValue = "false") boolean defaultAddress,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se da biste dodali adresu");
        }

        String streetClean = street != null ? street.trim() : "";
        String cityClean = city != null ? city.trim() : "";
        String postalClean = postalCode != null ? postalCode.trim() : "";
        String labelClean = (label == null || label.trim().isEmpty()) ? "Dostava" : label.trim();

        if (streetClean.isEmpty() || cityClean.isEmpty() || postalClean.isEmpty()) {
            redirectAttributes.addFlashAttribute("profileError", "Popunite ulicu, poštanski broj i grad.");
            return "redirect:/profile";
        }
        if (!postalClean.matches("^[0-9]{4,10}$")) {
            redirectAttributes.addFlashAttribute("profileError", "Poštanski broj mora sadržavati samo cifre (4 do 10 znakova).");
            return "redirect:/profile";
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
                labelClean,
                streetClean,
                cityClean,
                postalClean,
                defaultAddress || existing.isEmpty()
        );
        addressRepository.save(newAddress);
        redirectAttributes.addFlashAttribute("profileSuccess", "Adresa je dodana.");
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses/{id}/default")
    public String setDefaultAddress(@PathVariable Long id,
                                    HttpSession session,
                                    RedirectAttributes redirectAttributes) {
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
            redirectAttributes.addFlashAttribute("profileSuccess", "Podrazumijevana adresa je ažurirana.");
        } else {
            redirectAttributes.addFlashAttribute("profileError", "Adresa nije pronađena.");
        }
        return "redirect:/profile";
    }

    @PostMapping("/profile/addresses/{id}/delete")
    public String deleteAddress(@PathVariable Long id,
                                HttpSession session,
                                RedirectAttributes redirectAttributes) {
        User loggedUser = RoleGuard.getLoggedUser(session);
        if (loggedUser == null) {
            return redirectToLogin("Prijavite se");
        }

        Optional<Address> targetOpt = addressRepository.findByIdAndUserId(id, loggedUser.getId());
        if (targetOpt.isPresent()) {
            addressRepository.delete(targetOpt.get());
            redirectAttributes.addFlashAttribute("profileSuccess", "Adresa je obrisana.");
        } else {
            redirectAttributes.addFlashAttribute("profileError", "Adresa nije pronađena.");
        }
        return "redirect:/profile";
    }
}