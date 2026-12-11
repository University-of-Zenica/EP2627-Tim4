package com.example.bhpay.config;

import com.example.bhpay.model.Merchant;
import com.example.bhpay.model.User;
import com.example.bhpay.repository.MerchantRepository;
import com.example.bhpay.repository.UserRepository;
import com.example.bhpay.service.PasswordHelper;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
@Order(1)
public class MerchantDataInitializer implements CommandLineRunner {

    private final MerchantRepository merchantRepository;
    private final UserRepository userRepository;

    public MerchantDataInitializer(
            MerchantRepository merchantRepository,
            UserRepository userRepository) {
        this.merchantRepository = merchantRepository;
        this.userRepository = userRepository;
    }

    @Override
    public void run(String... args) {

        // Kreiranje testnih trgovaca
        if (merchantRepository.count() == 0) {
            merchantRepository.saveAll(List.of(
                    new Merchant(
                            "Bosanska Kahva d.o.o.",
                            "4200000000011",
                            "BA411990490000000011",
                            new BigDecimal("2.50"),
                            "Sarajevo"
                    ),
                    new Merchant(
                            "Planinski Med Igman",
                            "4200000000022",
                            "BA093380004800000022",
                            new BigDecimal("2.20"),
                            "Konjic"
                    ),
                    new Merchant(
                            "Zeleni Čaj Bosne d.o.o.",
                            "4200000000033",
                            "BA271610000000000033",
                            new BigDecimal("3.00"),
                            "Tuzla"
                    ),
                    new Merchant(
                            "Domaći Specijaliteti Una",
                            "4200000000044",
                            "BA675520000000000044",
                            new BigDecimal("1.90"),
                            "Bihać"
                    ),
                    new Merchant(
                            "Hercegovačka Riznica",
                            "4200000000055",
                            "BA041010000000000055",
                            new BigDecimal("2.40"),
                            "Mostar"
                    ),
                    new Merchant(
                            "Krajiška Trpeza",
                            "4200000000066",
                            "BA811290000000000066",
                            new BigDecimal("2.10"),
                            "Cazin"

                    )
                    ));
        }

        // Povezivanje svakog trgovca sa njegovim korisničkim računom
        List<Merchant> merchants = merchantRepository.findAll(
                Sort.by(Sort.Direction.ASC, "id")
        );

        for (int i = 0; i < merchants.size(); i++) {

            Merchant merchant = merchants.get(i);

            // Ako trgovac već ima korisnički račun, preskačemo ga
            if (merchant.getUser() != null) {
                continue;
            }

            String email = i == 0
                    ? "trgovac@bhpay.ba"
                    : "trgovac" + (i + 1) + "@bhpay.ba";

            User user = userRepository.findByEmail(email)
                    .orElseGet(() -> userRepository.save(
                            new User(
                                    merchant.getName(),
                                    email,
                                    PasswordHelper.hashSha256("123456"),
                                    "TRGOVAC"
                            )
                    ));

            merchant.setUser(user);
            merchantRepository.save(merchant);
        }
    }
}
