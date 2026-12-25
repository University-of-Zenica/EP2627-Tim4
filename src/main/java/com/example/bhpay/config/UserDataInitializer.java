package com.example.bhpay.config;

import com.example.bhpay.model.User;
import com.example.bhpay.repository.UserRepository;
import com.example.bhpay.service.PasswordHelper;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Configuration
public class UserDataInitializer {

    @Bean
    @Order(0)
    CommandLineRunner initUsers(UserRepository userRepository) {
        return args -> {
            if (!userRepository.existsByEmail("kupac@bhpay.ba")) {
                userRepository.save(new User(
                        "Kupac Test",
                        "kupac@bhpay.ba",
                        PasswordHelper.hashSha256("123456"),
                        "KUPAC"
                ));
            }
            // Ostali trgovci (trgovac2..trgovac6) se kreiraju i povezuju u MerchantDataInitializer (@Order(1))
            if (!userRepository.existsByEmail("trgovac@bhpay.ba")) {
                userRepository.save(new User(
                        "Bosanska Kahva d.o.o.",
                        "trgovac@bhpay.ba",
                        PasswordHelper.hashSha256("123456"),
                        "TRGOVAC"
                ));
            }
        };
    }
}