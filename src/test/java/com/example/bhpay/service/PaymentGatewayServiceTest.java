package com.example.bhpay.service;

import com.example.bhpay.model.CardDetails;
import com.example.bhpay.model.Order;
import com.example.bhpay.model.PaymentTransaction;
import com.example.bhpay.model.TransactionStatus;
import com.example.bhpay.repository.CardDetailsRepository;
import com.example.bhpay.repository.OrderRepository;
import com.example.bhpay.repository.PaymentTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentGatewayServiceTest {

    @Mock
    private PaymentTransactionRepository transactionRepository;

    @Mock
    private CardDetailsRepository cardDetailsRepository;

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private PaymentGatewayService paymentGatewayService;

    @BeforeEach
    void setUp() {
        lenient().when(transactionRepository.save(any(PaymentTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(cardDetailsRepository.save(any(CardDetails.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Order createOrder(Long id, BigDecimal amount) {
        Order order = new Order();
        order.setId(id);
        order.setAmount(amount);
        order.setCustomerName("Kupac Test");
        order.setCustomerEmail("kupac@bhpay.ba");
        order.setStatus("NA_CEKANJU");
        return order;
    }

    private PaymentTransaction createPendingTx(String ref, Order order) {
        PaymentTransaction tx = new PaymentTransaction();
        tx.setTransactionReference(ref);
        tx.setOrder(order);
        tx.setAmountBam(order.getAmount());
        tx.setAmountEur(new BigDecimal("10.00"));
        tx.setStatus(TransactionStatus.PENDING);
        return tx;
    }

    @Test
    void initiateTransaction_CreatesPendingTransactionWithAccurateEurConversion() {
        Order order = createOrder(1L, new BigDecimal("19.56"));
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(transactionRepository.findByOrderId(1L)).thenReturn(Optional.empty());

        PaymentTransaction tx = paymentGatewayService.initiateTransaction(1L);

        assertEquals(TransactionStatus.PENDING, tx.getStatus());
        assertEquals(new BigDecimal("19.56"), tx.getAmountBam());
        assertEquals(new BigDecimal("10.00"), tx.getAmountEur());
        assertTrue(tx.getTransactionReference().startsWith("BHP-"));
        assertNotNull(tx.getIdempotencyKey());
    }

    @Test
    void vatAndTotalCalculation_MatchesP04RulesWithoutRoundingDrift() {
        BigDecimal grossTotal = new BigDecimal("31.50");
        BigDecimal net = paymentGatewayService.calculateNetAmount(grossTotal);
        BigDecimal vat = paymentGatewayService.calculateVatAmount(grossTotal);

        assertEquals(new BigDecimal("26.92"), net);
        assertEquals(new BigDecimal("4.58"), vat);
        assertEquals(grossTotal, net.add(vat));
    }

    @Test
    void completePayPalPayment_WhenCompleted_UpdatesTransactionAndOrderCleanly() {
        Order order = createOrder(14L, new BigDecimal("31.50"));
        PaymentTransaction tx = createPendingTx("BHP-PP01", order);
        tx.setAmountEur(new BigDecimal("16.11"));
        tx.setIdempotencyKey("idem_pp_01");
        when(transactionRepository.findByTransactionReference("BHP-PP01")).thenReturn(Optional.of(tx));

        PaymentTransaction completed = paymentGatewayService.completePayPalPayment(
                "BHP-PP01", "8AB12345PP", "CAP-998877", "COMPLETED"
        );

        assertEquals(TransactionStatus.APPROVED, completed.getStatus());
        assertEquals("PAYPAL_SANDBOX", completed.getPaymentProvider());
        assertEquals("8AB12345PP", completed.getPaypalOrderId());
        assertEquals("PLACENO", order.getStatus());
        assertEquals("PayPal Sandbox", order.getPaymentMethod());
        assertEquals(new BigDecimal("31.50"), completed.getAmountBam());
        assertNotNull(completed.getCompletedAt());
    }

    @Test
    void completePayPalPayment_DuplicateCall_ReturnsSameResultWithoutDoublePosting() {
        Order order = createOrder(15L, new BigDecimal("31.50"));
        PaymentTransaction tx = createPendingTx("BHP-PPDUP", order);
        tx.setIdempotencyKey("idem_pp_dup");
        when(transactionRepository.findByTransactionReference("BHP-PPDUP")).thenReturn(Optional.of(tx));

        PaymentTransaction firstCall = paymentGatewayService.completePayPalPayment(
                "BHP-PPDUP", "8AB99999PP", "CAP-111222", "COMPLETED"
        );
        PaymentTransaction secondCall = paymentGatewayService.completePayPalPayment(
                "BHP-PPDUP", "8AB99999PP", "CAP-111222", "COMPLETED"
        );

        assertSame(firstCall, secondCall);
        assertEquals(TransactionStatus.APPROVED, secondCall.getStatus());
        verify(orderRepository, times(1)).save(order);
        verify(transactionRepository, times(1)).save(tx);
    }

    @Test
    void recordPayPalError_StoresTimeoutOrApiErrorWhileKeepingRetryablePendingState() {
        Order order = createOrder(16L, new BigDecimal("25.00"));
        PaymentTransaction tx = createPendingTx("BHP-PPERR", order);
        when(transactionRepository.findByTransactionReference("BHP-PPERR")).thenReturn(Optional.of(tx));

        PaymentTransaction updated = paymentGatewayService.recordPayPalError(
                "BHP-PPERR",
                "Isteklo je vrijeme čekanja (timeout) prilikom povezivanja sa PayPal Sandbox servisom."
        );

        assertEquals(TransactionStatus.PENDING, updated.getStatus());
        assertEquals("NA_CEKANJU", order.getStatus());
        assertTrue(updated.getBankResponseMessage().contains("timeout"));
    }

    @Test
    void submitCardDetails_BelowOrEqual15Km_ApprovesImmediatelyWithout3DS() {
        Order order = createOrder(2L, new BigDecimal("15.00"));
        PaymentTransaction tx = createPendingTx("BHP-LOW15", order);
        when(transactionRepository.findByTransactionReference("BHP-LOW15")).thenReturn(Optional.of(tx));

        PaymentTransaction result = paymentGatewayService.submitCardDetails(
                "BHP-LOW15", "Kupac Test", "4532 0151 1283 0366", "12/29", "123"
        );

        assertEquals(TransactionStatus.APPROVED, result.getStatus());
        assertFalse(result.isThreeDSecureVerified());
        assertEquals("PLACENO", order.getStatus());
        assertNotNull(result.getCardDetails());
        assertEquals("VISA", result.getCardDetails().getCardBrand());
        assertEquals("**** **** **** 0366", result.getCardDetails().getMaskedCardNumber());
        assertTrue(result.getCardDetails().getPaymentToken().startsWith("tok_"));
    }

    @Test
    void submitCardDetails_Above15Km_RequiresThreeDSecureVerification() {
        Order order = createOrder(3L, new BigDecimal("32.00"));
        PaymentTransaction tx = createPendingTx("BHP-HIGH32", order);
        when(transactionRepository.findByTransactionReference("BHP-HIGH32")).thenReturn(Optional.of(tx));

        PaymentTransaction result = paymentGatewayService.submitCardDetails(
                "BHP-HIGH32", "Kupac Test", "5425 2334 3010 9903", "12/29", "456"
        );

        assertEquals(TransactionStatus.PENDING, result.getStatus());
        assertTrue(paymentGatewayService.requiresThreeDSecure(result));
        assertEquals("MASTERCARD", result.getCardDetails().getCardBrand());
    }

    @Test
    void verifyThreeDSecure_WithValidOtp_ApprovesTransactionAndMarksOrderPaid() {
        Order order = createOrder(4L, new BigDecimal("45.00"));
        PaymentTransaction tx = createPendingTx("BHP-3DSOK", order);
        tx.setCardDetails(new CardDetails("KUPAC TEST", "**** **** **** 0366", "VISA", "12/29", "tok_test"));
        when(transactionRepository.findByTransactionReference("BHP-3DSOK")).thenReturn(Optional.of(tx));

        PaymentTransaction result = paymentGatewayService.verifyThreeDSecure("BHP-3DSOK", "123456");

        assertEquals(TransactionStatus.APPROVED, result.getStatus());
        assertTrue(result.isThreeDSecureVerified());
        assertEquals("PLACENO", order.getStatus());
        assertTrue(result.getBankResponseMessage().contains("Kod 00"));
    }

    @Test
    void verifyThreeDSecure_ThreeWrongAttempts_DeclinesTransactionAndMarksOrderDeclined() {
        Order order = createOrder(5L, new BigDecimal("50.00"));
        PaymentTransaction tx = createPendingTx("BHP-3DSFAIL", order);
        tx.setCardDetails(new CardDetails("KUPAC TEST", "**** **** **** 0366", "VISA", "12/29", "tok_test"));
        when(transactionRepository.findByTransactionReference("BHP-3DSFAIL")).thenReturn(Optional.of(tx));

        assertThrows(IllegalArgumentException.class,
                () -> paymentGatewayService.verifyThreeDSecure("BHP-3DSFAIL", "111111"));
        assertThrows(IllegalArgumentException.class,
                () -> paymentGatewayService.verifyThreeDSecure("BHP-3DSFAIL", "222222"));

        PaymentTransaction declined = paymentGatewayService.verifyThreeDSecure("BHP-3DSFAIL", "333333");

        assertEquals(TransactionStatus.DECLINED, declined.getStatus());
        assertEquals("ODBIJENO", order.getStatus());
        assertTrue(declined.getBankResponseMessage().contains("Kod 55"));
    }

    @Test
    void submitCardDetails_InsufficientFundsCard_DeclinesWithCode51() {
        Order order = createOrder(6L, new BigDecimal("10.00"));
        PaymentTransaction tx = createPendingTx("BHP-NOFUNDS", order);
        when(transactionRepository.findByTransactionReference("BHP-NOFUNDS")).thenReturn(Optional.of(tx));

        PaymentTransaction result = paymentGatewayService.submitCardDetails(
                "BHP-NOFUNDS", "Kupac Test", "4532 0151 1283 0002", "12/29", "123"
        );

        assertEquals(TransactionStatus.DECLINED, result.getStatus());
        assertEquals("ODBIJENO", order.getStatus());
        assertTrue(result.getBankResponseMessage().contains("Kod 51"));
    }

    @Test
    void submitCardDetails_BlockedCard_DeclinesWithCode05() {
        Order order = createOrder(7L, new BigDecimal("12.00"));
        PaymentTransaction tx = createPendingTx("BHP-BLOCKED", order);
        when(transactionRepository.findByTransactionReference("BHP-BLOCKED")).thenReturn(Optional.of(tx));

        PaymentTransaction result = paymentGatewayService.submitCardDetails(
                "BHP-BLOCKED", "Kupac Test", "4532 0151 1281 9997", "12/29", "123"
        );

        assertEquals(TransactionStatus.DECLINED, result.getStatus());
        assertEquals("ODBIJENO", order.getStatus());
        assertTrue(result.getBankResponseMessage().contains("Kod 05"));
    }

    @Test
    void submitCardDetails_InvalidLuhnNumber_ThrowsException() {
        Order order = createOrder(8L, new BigDecimal("10.00"));
        PaymentTransaction tx = createPendingTx("BHP-BADLUHN", order);
        when(transactionRepository.findByTransactionReference("BHP-BADLUHN")).thenReturn(Optional.of(tx));

        assertThrows(IllegalArgumentException.class, () ->
                paymentGatewayService.submitCardDetails(
                        "BHP-BADLUHN", "Kupac Test", "4532 0151 1283 0365", "12/29", "123"
                ));
    }

    @Test
    void submitCardDetails_ExpiredCard_ThrowsException() {
        Order order = createOrder(9L, new BigDecimal("10.00"));
        PaymentTransaction tx = createPendingTx("BHP-EXP", order);
        when(transactionRepository.findByTransactionReference("BHP-EXP")).thenReturn(Optional.of(tx));

        assertThrows(IllegalArgumentException.class, () ->
                paymentGatewayService.submitCardDetails(
                        "BHP-EXP", "Kupac Test", "4532 0151 1283 0366", "01/20", "123"
                ));
    }

    @Test
    void submitCardDetails_InvalidCvv_ThrowsException() {
        Order order = createOrder(10L, new BigDecimal("10.00"));
        PaymentTransaction tx = createPendingTx("BHP-BADCVV", order);
        when(transactionRepository.findByTransactionReference("BHP-BADCVV")).thenReturn(Optional.of(tx));

        assertThrows(IllegalArgumentException.class, () ->
                paymentGatewayService.submitCardDetails(
                        "BHP-BADCVV", "Kupac Test", "4532 0151 1283 0366", "12/29", "12"
                ));
    }

    @Test
    void submitCardDetails_AlreadyApprovedTransaction_ThrowsIllegalStateException() {
        Order order = createOrder(11L, new BigDecimal("10.00"));
        PaymentTransaction tx = createPendingTx("BHP-DONE", order);
        tx.setStatus(TransactionStatus.APPROVED);
        when(transactionRepository.findByTransactionReference("BHP-DONE")).thenReturn(Optional.of(tx));

        assertThrows(IllegalStateException.class, () ->
                paymentGatewayService.submitCardDetails(
                        "BHP-DONE", "Kupac Test", "4532 0151 1283 0366", "12/29", "123"
                ));
    }

    @Test
    void submitCardDetailsIdempotent_DuplicateCallWithSameKey_ReturnsExistingWithoutDoubleCharge() {
        Order order = createOrder(12L, new BigDecimal("10.00"));
        PaymentTransaction approvedTx = createPendingTx("BHP-IDEM", order);
        approvedTx.setIdempotencyKey("idem_abc123");
        approvedTx.setStatus(TransactionStatus.APPROVED);

        when(transactionRepository.findByIdempotencyKey("idem_abc123")).thenReturn(Optional.of(approvedTx));

        PaymentTransaction secondCall = paymentGatewayService.submitCardDetailsIdempotent(
                "BHP-IDEM", "idem_abc123", "Kupac Test", "4532 0151 1283 0366", "12/29", "123"
        );

        assertSame(approvedTx, secondCall);
        verify(cardDetailsRepository, never()).save(any());
    }

    @Test
    void cancelTransaction_SetsCancelledStatusOnTransactionAndOrder() {
        Order order = createOrder(13L, new BigDecimal("10.00"));
        PaymentTransaction pendingTx = createPendingTx("BHP-CANCEL", order);
        when(transactionRepository.findByTransactionReference("BHP-CANCEL")).thenReturn(Optional.of(pendingTx));

        PaymentTransaction cancelled = paymentGatewayService.cancelTransaction("BHP-CANCEL", "Kupac otkazao plaćanje.");

        assertEquals(TransactionStatus.CANCELLED, cancelled.getStatus());
        assertEquals("OTKAZANO", order.getStatus());
    }
}