package com.example.bhpay.service;

import com.example.bhpay.model.Merchant;
import com.example.bhpay.repository.MerchantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MerchantServiceTest {

    private static final String VALID_BH_IBAN = "BA660000000000000000";

    @Mock
    private MerchantRepository merchantRepository;

    @InjectMocks
    private MerchantService merchantService;

    @BeforeEach
    void setUp() {
        lenient().when(merchantRepository.save(any(Merchant.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createMerchant_WithValidBhJibAndIban_SavesMerchant() {
        when(merchantRepository.existsByJib("4200000000014")).thenReturn(false);
        when(merchantRepository.existsByIban(VALID_BH_IBAN)).thenReturn(false);

        Merchant created = merchantService.createMerchant(
                "Bosanska Kahva d.o.o.",
                "4200000000014",
                VALID_BH_IBAN,
                new BigDecimal("2.50"),
                "Visoko"
        );

        assertEquals("Bosanska Kahva d.o.o.", created.getName());
        assertEquals("4200000000014", created.getJib());
        assertEquals(new BigDecimal("2.50"), created.getCommissionRate());
    }

    @Test
    void createMerchant_WithInvalidJibLength_ThrowsException() {
        assertThrows(IllegalArgumentException.class, () ->
                merchantService.createMerchant(
                        "Test Trgovac",
                        "12345",
                        VALID_BH_IBAN,
                        new BigDecimal("2.50"),
                        "Zenica"
                ));
    }

    @Test
    void createMerchant_WithInvalidBhIbanChecksum_ThrowsException() {
        assertThrows(IllegalArgumentException.class, () ->
                merchantService.createMerchant(
                        "Test Trgovac",
                        "4200000000014",
                        "BA003380004800000089",
                        new BigDecimal("2.50"),
                        "Zenica"
                ));
    }

    @Test
    void createMerchant_WithDuplicateJib_ThrowsException() {
        when(merchantRepository.existsByJib("4200000000014")).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () ->
                merchantService.createMerchant(
                        "Duplikat d.o.o.",
                        "4200000000014",
                        VALID_BH_IBAN,
                        new BigDecimal("2.00"),
                        "Sarajevo"
                ));
    }
}