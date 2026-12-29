package com.example.bhpay.service;

import com.example.bhpay.model.*;
import com.example.bhpay.repository.CardDetailsRepository;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.repository.PaymentTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class PaymentGatewayService {

    public static final BigDecimal EUR_EXCHANGE_RATE = new BigDecimal("1.95583");
    public static final BigDecimal VAT_RATE = new BigDecimal("0.17");
    public static final BigDecimal VAT_DIVISOR = new BigDecimal("1.17");
    private static final BigDecimal THREE_DS_THRESHOLD = new BigDecimal("15.00");
    private static final int MAX_3DS_ATTEMPTS = 3;

    private final PaymentTransactionRepository transactionRepository;
    private final CardDetailsRepository cardDetailsRepository;
    private final OrderRepository orderRepository;
    private final Map<String, Integer> threeDsAttempts = new ConcurrentHashMap<>();

    public PaymentGatewayService(PaymentTransactionRepository transactionRepository,
                                 CardDetailsRepository cardDetailsRepository,
                                 OrderRepository orderRepository) {
        this.transactionRepository = transactionRepository;
        this.cardDetailsRepository = cardDetailsRepository;
        this.orderRepository = orderRepository;
    }

    /**
     * P04 obračun: maloprodajna cijena u BiH sadrži 17% PDV-a.
     * Osnovica (neto) = Bruto / 1.17 zaokruženo na 2 decimale.
     */
    public BigDecimal calculateNetAmount(BigDecimal grossAmountBam) {
        if (grossAmountBam == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return grossAmountBam.divide(VAT_DIVISOR, 2, RoundingMode.HALF_UP);
    }

    /**
     * P04 obračun: PDV (17%) = Bruto - Osnovica (osigurava da Osnovica + PDV == Bruto bez greške zaokruživanja).
     */
    public BigDecimal calculateVatAmount(BigDecimal grossAmountBam) {
        if (grossAmountBam == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal gross = grossAmountBam.setScale(2, RoundingMode.HALF_UP);
        return gross.subtract(calculateNetAmount(gross)).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal convertBamToEur(BigDecimal amountBam) {
        if (amountBam == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return amountBam.divide(EUR_EXCHANGE_RATE, 2, RoundingMode.HALF_UP);
    }

    @Transactional
    public PaymentTransaction initiateTransaction(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Narudžba ne postoji: " + orderId));

        if (order.getAmount() == null || order.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Iznos narudžbe mora biti veći od 0.00 KM.");
        }

        return transactionRepository.findByOrderId(orderId).map(existing -> {
            if (existing.getStatus() == TransactionStatus.DECLINED
                    || existing.getStatus() == TransactionStatus.CANCELLED) {
                existing.setStatus(TransactionStatus.PENDING);
                existing.setThreeDSecureVerified(false);
                existing.setBankResponseMessage(null);
                existing.setCompletedAt(null);
                existing.setPaypalOrderId(null);
                existing.setAmountBam(order.getAmount().setScale(2, RoundingMode.HALF_UP));
                existing.setAmountEur(convertBamToEur(order.getAmount()));
                existing.setIdempotencyKey("idem_" + UUID.randomUUID());
                threeDsAttempts.remove(existing.getTransactionReference());
                order.setStatus("NA_CEKANJU");
                orderRepository.save(order);
                return transactionRepository.save(existing);
            }
            if (existing.getStatus() == TransactionStatus.PENDING) {
                BigDecimal expectedBam = order.getAmount().setScale(2, RoundingMode.HALF_UP);
                if (existing.getAmountBam() == null || existing.getAmountBam().compareTo(expectedBam) != 0) {
                    existing.setAmountBam(expectedBam);
                    existing.setAmountEur(convertBamToEur(expectedBam));
                }
                if (existing.getIdempotencyKey() == null) {
                    existing.setIdempotencyKey("idem_" + UUID.randomUUID());
                }
                return transactionRepository.save(existing);
            }
            return existing;
        }).orElseGet(() -> {
            PaymentTransaction tx = new PaymentTransaction();
            tx.setOrder(order);
            tx.setAmountBam(order.getAmount().setScale(2, RoundingMode.HALF_UP));
            tx.setAmountEur(convertBamToEur(order.getAmount()));
            tx.setTransactionReference("BHP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            tx.setIdempotencyKey("idem_" + UUID.randomUUID());
            tx.setPaymentProvider("PAYPAL_SANDBOX");
            tx.setStatus(TransactionStatus.PENDING);
            return transactionRepository.save(tx);
        });
    }

    @Transactional
    public PaymentTransaction recordPayPalOrderCreated(String txRef, String paypalOrderId) {
        PaymentTransaction tx = getByReference(txRef);
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return tx;
        }
        tx.setPaymentProvider("PAYPAL_SANDBOX");
        tx.setPaypalOrderId(paypalOrderId);
        tx.setStatus(TransactionStatus.PENDING);
        tx.setBankResponseMessage("Preusmjereno na PayPal Sandbox (" + paypalOrderId + "). Čeka se potvrda kupca.");
        return transactionRepository.save(tx);
    }

    @Transactional
    public PaymentTransaction recordPayPalError(String txRef, String errorMessage) {
        PaymentTransaction tx = getByReference(txRef);
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return tx;
        }
        tx.setPaymentProvider("PAYPAL_SANDBOX");
        tx.setStatus(TransactionStatus.PENDING);
        tx.setBankResponseMessage("Greška/timeout vanjskog servisa: " + errorMessage);
        Order order = tx.getOrder();
        if (order != null && !"PLACENO".equals(order.getStatus())) {
            order.setStatus("NA_CEKANJU");
            orderRepository.save(order);
        }
        return transactionRepository.save(tx);
    }

    @Transactional
    public PaymentTransaction completePayPalPayment(String txRef, String paypalOrderId, String captureId, String paypalStatus) {
        PaymentTransaction tx = getByReference(txRef);

        // Idempotentnost: ponovljeni poziv za već odobrenu transakciju vraća isti rezultat bez duplog knjiženja
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return tx;
        }

        if (tx.getIdempotencyKey() != null && !tx.getIdempotencyKey().isBlank()) {
            Optional<PaymentTransaction> alreadyApprovedByKey = transactionRepository.findByIdempotencyKey(tx.getIdempotencyKey());
            if (alreadyApprovedByKey.isPresent() && alreadyApprovedByKey.get().getStatus() == TransactionStatus.APPROVED) {
                return alreadyApprovedByKey.get();
            }
        }

        Order order = tx.getOrder();
        tx.setPaymentProvider("PAYPAL_SANDBOX");
        if (paypalOrderId != null && !paypalOrderId.isBlank()) {
            tx.setPaypalOrderId(paypalOrderId);
        }

        if ("COMPLETED".equalsIgnoreCase(paypalStatus)) {
            tx.setStatus(TransactionStatus.APPROVED);
            tx.setBankResponseMessage("PayPal Sandbox odobreno (Capture ID: " + captureId + ").");
            tx.setCompletedAt(LocalDateTime.now());
            order.setStatus("PLACENO");
            order.setPaymentMethod("PayPal Sandbox");
        } else {
            tx.setStatus(TransactionStatus.DECLINED);
            tx.setBankResponseMessage("PayPal Sandbox nije potvrdio uplatu (Status: " + paypalStatus + ").");
            tx.setCompletedAt(LocalDateTime.now());
            order.setStatus("ODBIJENO");
        }

        orderRepository.save(order);
        return transactionRepository.save(tx);
    }

    @Transactional
    public PaymentTransaction submitCardDetails(String txRef, String cardHolderName,
                                                String rawCardNumber, String expiryDate, String cvv) {
        return submitCardDetailsIdempotent(txRef, null, cardHolderName, rawCardNumber, expiryDate, cvv);
    }

    @Transactional
    public PaymentTransaction submitCardDetailsIdempotent(String txRef, String idempotencyKey,
                                                          String cardHolderName, String rawCardNumber,
                                                          String expiryDate, String cvv) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<PaymentTransaction> alreadyProcessed = transactionRepository.findByIdempotencyKey(idempotencyKey);
            if (alreadyProcessed.isPresent() && alreadyProcessed.get().getStatus() != TransactionStatus.PENDING) {
                return alreadyProcessed.get();
            }
        }

        PaymentTransaction tx = getByReference(txRef);

        if (tx.getStatus() == TransactionStatus.APPROVED) {
            if (idempotencyKey != null && !idempotencyKey.isBlank() && idempotencyKey.equals(tx.getIdempotencyKey())) {
                return tx;
            }
            throw new IllegalStateException("Ova transakcija je već uspješno plaćena.");
        }
        if (tx.getStatus() == TransactionStatus.DECLINED || tx.getStatus() == TransactionStatus.CANCELLED) {
            return tx;
        }

        String cleanNumber = rawCardNumber == null ? "" : rawCardNumber.replaceAll("[\\s-]+", "");
        String cleanExpiry = expiryDate == null ? "" : expiryDate.trim();
        String cleanCvv = cvv == null ? "" : cvv.trim();

        if (cardHolderName == null || cardHolderName.trim().length() < 3) {
            throw new IllegalArgumentException("Unesite ispravno ime i prezime vlasnika kartice (min. 3 znaka).");
        }
        if (!isValidLuhn(cleanNumber)) {
            throw new IllegalArgumentException("Broj kartice nije validan (neuspjela Luhn provjera kontrolne cifre).");
        }
        if (!isValidExpiryDate(cleanExpiry)) {
            throw new IllegalArgumentException("Kartica je istekla ili format datuma isteka (MM/YY) nije ispravan.");
        }
        if (!cleanCvv.matches("\\d{3,4}")) {
            throw new IllegalArgumentException("CVV sigurnosni kod mora sadržavati tačno 3 ili 4 cifre.");
        }

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            tx.setIdempotencyKey(idempotencyKey);
        }

        String brand = detectCardBrand(cleanNumber);
        String masked = "**** **** **** " + cleanNumber.substring(cleanNumber.length() - 4);
        String token = "tok_" + UUID.randomUUID().toString().replace("-", "");

        CardDetails card = new CardDetails(cardHolderName.trim().toUpperCase(), masked, brand, cleanExpiry, token);
        cardDetailsRepository.save(card);
        tx.setCardDetails(card);
        tx.setPaymentProvider("BHPAY_CARD");
        threeDsAttempts.remove(txRef);

        if (tx.getAmountBam().compareTo(THREE_DS_THRESHOLD) <= 0) {
            tx.setThreeDSecureVerified(false);
            return authorizeWithBank(tx, cleanNumber);
        }

        tx.setBankResponseMessage("Potrebna 3D Secure verifikacija.");
        return transactionRepository.save(tx);
    }

    @Transactional
    public PaymentTransaction verifyThreeDSecure(String txRef, String otpCode) {
        PaymentTransaction tx = getByReference(txRef);

        if (tx.getStatus() == TransactionStatus.APPROVED || tx.getStatus() == TransactionStatus.DECLINED) {
            return tx;
        }
        if (tx.getCardDetails() == null) {
            throw new IllegalStateException("Podaci kartice nisu uneseni.");
        }

        String cleanOtp = otpCode == null ? "" : otpCode.trim();
        if (!cleanOtp.matches("\\d{6}")) {
            throw new IllegalArgumentException("3D Secure OTP kod mora sadržavati tačno 6 cifara.");
        }

        if (!"123456".equals(cleanOtp)) {
            int attempts = threeDsAttempts.merge(txRef, 1, Integer::sum);
            int remaining = MAX_3DS_ATTEMPTS - attempts;

            if (remaining <= 0) {
                threeDsAttempts.remove(txRef);
                tx.setStatus(TransactionStatus.DECLINED);
                tx.setBankResponseMessage("Odbijeno (Kod 55): Prekoračen maksimalan broj pogrešnih 3D Secure OTP pokušaja.");
                tx.setCompletedAt(LocalDateTime.now());
                Order order = tx.getOrder();
                order.setStatus("ODBIJENO");
                orderRepository.save(order);
                return transactionRepository.save(tx);
            }

            throw new IllegalArgumentException("Neispravan 3D Secure OTP kod. Preostalo pokušaja: " + remaining + ". (Testni kod: 123456)");
        }

        threeDsAttempts.remove(txRef);
        tx.setThreeDSecureVerified(true);
        String last4 = tx.getCardDetails().getMaskedCardNumber().substring(15);
        return authorizeWithBank(tx, last4);
    }

    @Transactional
    public PaymentTransaction cancelTransaction(String txRef, String reason) {
        PaymentTransaction tx = getByReference(txRef);
        if (tx.getStatus() == TransactionStatus.APPROVED) {
            return tx;
        }
        tx.setStatus(TransactionStatus.CANCELLED);
        tx.setBankResponseMessage(reason != null ? reason : "Plaćanje je otkazano od strane kupca.");
        tx.setCompletedAt(LocalDateTime.now());
        Order order = tx.getOrder();
        order.setStatus("OTKAZANO");
        orderRepository.save(order);
        return transactionRepository.save(tx);
    }

    private PaymentTransaction authorizeWithBank(PaymentTransaction tx, String cardNumberOrLast4) {
        Order order = tx.getOrder();

        if (cardNumberOrLast4.endsWith("0002")) {
            tx.setStatus(TransactionStatus.DECLINED);
            tx.setBankResponseMessage("Odbijeno (Kod 51): Nedovoljno sredstava na računu.");
            order.setStatus("ODBIJENO");
        } else if (cardNumberOrLast4.endsWith("9997")) {
            tx.setStatus(TransactionStatus.DECLINED);
            tx.setBankResponseMessage("Odbijeno (Kod 05): Kartica je ograničena ili blokirana.");
            order.setStatus("ODBIJENO");
        } else {
            tx.setStatus(TransactionStatus.APPROVED);
            tx.setBankResponseMessage("Odobreno (Kod 00): Transakcija uspješno realizovana.");
            order.setStatus("PLACENO");
        }

        tx.setCompletedAt(LocalDateTime.now());
        orderRepository.save(order);
        return transactionRepository.save(tx);
    }

    public boolean requiresThreeDSecure(PaymentTransaction tx) {
        return tx.getAmountBam().compareTo(THREE_DS_THRESHOLD) > 0 && !tx.isThreeDSecureVerified();
    }

    public PaymentTransaction getByReference(String txRef) {
        return transactionRepository.findByTransactionReference(txRef)
                .orElseThrow(() -> new IllegalArgumentException("Transakcija nije pronađena: " + txRef));
    }

    public static boolean isValidLuhn(String number) {
        if (number == null || !number.matches("\\d{13,19}")) {
            return false;
        }
        int sum = 0;
        boolean alternate = false;
        for (int i = number.length() - 1; i >= 0; i--) {
            int n = Character.getNumericValue(number.charAt(i));
            if (alternate) {
                n *= 2;
                if (n > 9) {
                    n -= 9;
                }
            }
            sum += n;
            alternate = !alternate;
        }
        return (sum % 10 == 0);
    }

    public static String detectCardBrand(String number) {
        if (number.startsWith("4")) return "VISA";
        if (number.matches("^5[1-5].*") || number.matches("^2[2-7].*")) return "MASTERCARD";
        return "OSTALO";
    }

    public static boolean isValidExpiryDate(String expiry) {
        if (expiry == null || !expiry.matches("(0[1-9]|1[0-2])/\\d{2}")) {
            return false;
        }
        try {
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM/yy");
            YearMonth exp = YearMonth.parse(expiry, formatter);
            return !exp.isBefore(YearMonth.now());
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}