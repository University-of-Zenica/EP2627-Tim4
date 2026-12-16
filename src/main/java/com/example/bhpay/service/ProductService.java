package com.example.bhpay.service;

import com.example.bhpay.model.Product;
import com.example.bhpay.model.Merchant;
import com.example.bhpay.repository.MerchantRepository;
import com.example.bhpay.repository.ProductRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final MerchantRepository merchantRepository;

    public ProductService(ProductRepository productRepository,
                          MerchantRepository merchantRepository) {
        this.productRepository = productRepository;
        this.merchantRepository = merchantRepository;
    }

    public List<Product> getAllProducts() {
        return productRepository.findAll();
    }

    public List<Product> getProductsByMerchant(Long merchantId) {
        return productRepository.findByMerchantIdOrderByIdDesc(merchantId);   }

    public Product addProductForMerchant(Long merchantId,
                                         String name,
                                         String description,
                                         String category,
                                         BigDecimal price) {

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Naziv proizvoda je obavezan."
            );
        }

        if (price == null || price.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Cijena mora biti veća od 0 KM."
            );
        }

        if (price.scale() > 2) {
            price = price.setScale(2, RoundingMode.HALF_UP);
        }

        Merchant merchant = merchantRepository.findById(merchantId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Trgovac ne postoji."
                ));

        if (!merchant.isActive()) {
            throw new IllegalArgumentException(
                    "Neaktivan trgovac ne može dodavati proizvode."
            );
        }

        Product product = new Product(
                name.trim(),
                description == null ? "" : description.trim(),
                category == null ? "" : category.trim(),
                price,
                merchant
        );

        return productRepository.save(product);
    }

    public Product getProductById(Long id) {
        return productRepository.findById(id).orElse(null);
    }

    public List<Product> searchProducts(String query) {
        if (query == null || query.isBlank()) {
            return productRepository.findAll();
        }
        return productRepository.findByNameContainingIgnoreCase(query.trim());
    }
}
