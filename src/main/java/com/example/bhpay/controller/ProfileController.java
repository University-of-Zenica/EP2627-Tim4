package com.example.bhpay.controller;

import com.example.bhpay.model.ShoppingCart;
import com.example.bhpay.model.User;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Controller
public class ProfileController {

    @GetMapping("/profile")
    public String profilePage(HttpSession session, Model model) {
        User loggedUser = (User) session.getAttribute("loggedUser");
        if (loggedUser == null) {
            String msg = URLEncoder.encode("Prijavite se da biste vidjeli svoj profil", StandardCharsets.UTF_8);
            return "redirect:/login?message=" + msg;
        }

        ShoppingCart cart = (ShoppingCart) session.getAttribute("cart");
        int cartCount = (cart != null && loggedUser.getId().equals(cart.getOwnerUserId()))
                ? cart.getTotalCount()
                : 0;

        model.addAttribute("user", loggedUser);
        model.addAttribute("loggedUser", loggedUser);
        model.addAttribute("cartCount", cartCount);
        return "profile";
    }
}