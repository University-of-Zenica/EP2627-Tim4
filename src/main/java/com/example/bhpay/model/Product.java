package com.example.bhpay.model;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(length = 500)
    private String description;

    private String category;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price; // cijena u KM

    // Trgovac koji prodaje proizvod
    @ManyToOne(optional = false)
    @JoinColumn(name = "merchant_id")
    private Merchant merchant;

    public Product() {}

    public Product(String name, String description, String category, BigDecimal price, Merchant merchant) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.price = price;
        this.merchant = merchant;
    }

    @Transient
    public String getImageFile() {
        String n = name != null ? name.toLowerCase() : "";
        String c = category != null ? category.toLowerCase() : "";

        if (n.contains("ajvar")) return "ajvar.png";
        if (n.contains("bagrem")) return "bagremed.png";
        if (n.contains("kesten")) return "livadskimed.png";
        if (n.contains("kadulj")) return "kadulja.webp";
        if (n.contains("livad")) return "livadskimed.png";
        if (n.contains("planin")) return "med1.jpg";
        if (n.contains("kajmak")) return "kajmak2.jpg";
        if (n.contains("kamilic")) return "kamilicacaj.jpg";
        if (n.contains("nane")) return "nanacaj.png";
        if (n.contains("rahat") || n.contains("lokum")) return "rahatlokum.webp";
        if (n.contains("sipak") || n.contains("šipak") || n.contains("šipk")) return "sipak2.jpg";
        if (n.contains("krajiš") || n.contains("krajis") || n.contains("suhi sir")) return "travnickisir.jpg";
        if (n.contains("sir") || n.contains("travni")) return "travnickisir.jpg";
        if (n.contains("mljev")) return "brazil.jpg";
        if (n.contains("starograd")) return "zlatnadzezva.jpg";
        if (n.contains("kaf") || n.contains("džezv") || n.contains("dzezv")) return "zlatnadzezva.jpg";

        if (c.contains("med")) return "livadskimed.png";
        if (c.contains("čaj") || c.contains("caj")) return "kamilicacaj.jpg";
        if (c.contains("specijalitet")) return "ajvar.png";
        if (c.contains("slatkiš") || c.contains("slatkis")) return "rahatlokum.webp";
        return "zlatnadzezva.jpg";
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }

    public Merchant getMerchant() { return merchant; }
    public void setMerchant(Merchant merchant) { this.merchant = merchant; }
}
