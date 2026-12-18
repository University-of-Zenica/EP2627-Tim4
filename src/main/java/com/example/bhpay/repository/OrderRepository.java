package com.example.bhpay.repository;

import com.example.bhpay.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByMerchantIdOrderByIdDesc(Long merchantId);
    List<Order> findByMerchantIdAndStatusOrderByIdDesc(Long merchantId, String status);
    List<Order> findByCustomerIdOrderByIdDesc(Long customerId);
}