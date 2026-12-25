package com.example.bhpay.config;

import com.example.bhpay.model.User;
import jakarta.servlet.http.HttpSession;

public final class RoleGuard {

    private RoleGuard() {
    }

    public static User getLoggedUser(HttpSession session) {
        Object obj = session.getAttribute("loggedUser");
        return (obj instanceof User u) ? u : null;
    }

    public static boolean isMerchant(User user) {
        if (user == null || user.getRole() == null) {
            return false;
        }
        String r = user.getRole().trim().toUpperCase();
        return "TRGOVAC".equals(r) || "MERCHANT".equals(r);
    }

    public static boolean isAdmin(User user) {
        if (user == null || user.getRole() == null) {
            return false;
        }
        String r = user.getRole().trim().toUpperCase();
        return "ADMIN".equals(r);
    }

    public static boolean canAccessAdminOrders(User user) {
        return isMerchant(user) || isAdmin(user);
    }

    public static String blockMerchantFromBuyerPages(HttpSession session) {
        User user = getLoggedUser(session);
        if (isMerchant(user)) {
            return "redirect:/merchant/dashboard";
        }
        return null;
    }
}