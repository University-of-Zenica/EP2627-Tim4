# BHPay - Sistem za kartično plaćanje za BiH trgovce

[![BHPay CI](https://github.com/University-of-Zenica/EP2627-Tim4/actions/workflows/ci.yml/badge.svg)](https://github.com/University-of-Zenica/EP2627-Tim4/actions/workflows/ci.yml)

## Opis teme projekta
Ovaj projekat predstavlja rješenje za elektronsko poslovanje i online naplatu prilagođeno potrebama domaćih trgovaca na tržištu Bosne i Hercegovine.

Osnovni cilj aplikacije je simulacija savremenog sistema kartičnog plaćanja u e-trgovini. Sistem omogućava kupcima siguran odabir domaćih proizvoda, unos potrebnih podataka i provođenje procesa online transakcije, dok trgovcima pruža centralizovan pregled i praćenje uspješno realizovanih narudžbi u realnom vremenu. Projekat ima za cilj da prikaže praktičnu primjenu digitalnih platnih rješenja i unapređenje poslovanja malih i srednjih preduzeća kroz internet prodaju.

## Cilj i arhitektura sistema

U stvarnom okruženju integracija bankovnih payment gateway servisa u BiH zahtijeva produkcijske ugovore, JIB verifikaciju i fiskalizaciju. **BHPay** rješava taj izazov kroz interni simulator platnog procesora (`PaymentGatewayService`, `PaymentGatewayController`, `PaymentTransaction`, `CardDetails`, `TransactionStatus`), koji oponaša tok između internet prodavnice, platnog procesora i računa trgovca.

Aplikacija podržava naplatu u domaćoj valuti (**KM / BAM**), automatsku konverziju u **EUR** po fiksnom kursu (`1 EUR = 1.95583 KM`), multi-merchant podjelu narudžbi te automatski obračun ugovorene provizije platnog sistema za svakog trgovca. Prilikom pokretanja aplikacije baza podataka se automatski popunjava početnim trgovcima, proizvodima i korisničkim nalozima kroz `DataInitializer` klase.

```mermaid
erDiagram
    USERS ||--o| MERCHANTS : "vlasnik trgovine"
    MERCHANTS ||--o{ PRODUCTS : "nudi proizvode"
    MERCHANTS ||--o{ ORDERS : "prima narudzbe"
    PRODUCTS ||--o{ ORDERS : "sadrzi artikal"
    ORDERS ||--o| PAYMENT_TRANSACTIONS : "ima transakciju"
    CARD_DETAILS ||--o{ PAYMENT_TRANSACTIONS : "tokenizovana kartica"

    USERS {
        Long id PK
        String fullName
        String email
        String role
    }
    MERCHANTS {
        Long id PK
        String name
        String jib
        String iban
        BigDecimal commissionRate
        String city
    }
    PRODUCTS {
        Long id PK
        String name
        String category
        BigDecimal price
        Long merchant_id FK
    }
    ORDERS {
        Long id PK
        String customerName
        String customerEmail
        BigDecimal amount
        String status
        Long merchant_id FK
        Long product_id FK
    }
    PAYMENT_TRANSACTIONS {
        Long id PK
        String transactionReference
        BigDecimal amountBam
        BigDecimal amountEur
        String status
        boolean threeDSecureVerified
        String bankResponseMessage
        Long order_id FK
        Long card_details_id FK
    }
    CARD_DETAILS {
        Long id PK
        String cardHolderName
        String maskedCardNumber
        String cardBrand
        String expiryDate
        String paymentToken
    }
```

## Ključne funkcionalnosti

### 1. Modul za kupce
- **Katalog domaćih proizvoda:** Pregled artikala bosanskohercegovačkih proizvođača (kafa, med, čajevi, tradicionalni specijaliteti) uz filtriranje po kategorijama, pretragu, prikaz cijena u KM i jasno naznačenog trgovca.
- **Autentifikacija i korisničke uloge:** Registracija i prijava korisnika sa odvojenim pravima pristupa za kupce i trgovce (`AuthController`).
- **Korpa za kupovinu (`ShoppingCart`):** Dodavanje proizvoda u korpu od jednog ili više različitih trgovaca, izmjena količine i pregled pojedinačnih i ukupnih iznosa.
- **Simulacija kartičnog plaćanja (`CheckoutController` i `PaymentGatewayController`):**
    - Unos podataka platne kartice uz Luhn provjeru kontrolne cifre, validaciju datuma isteka (`MM/YY`) i `CVV` koda.
    - Maskiranje broja kartice (`**** **** **** 0366`) i generisanje sigurnosnog tokena (`tok_...`).
    - **3D Secure (OTP) provjera** za transakcije iznad `15.00 KM` (testni kod `123456`, najviše 3 pokušaja).
    - Elektronski slip nakon uspješnog plaćanja sa referencom transakcije (`BHP-...`), iznosima u KM i EUR te opcijom za štampanje ili čuvanje u PDF formatu.
- **Moje narudžbe:** Pregled istorije realizovanih narudžbi i detalja svake transakcije.

### 2. Modul za trgovce (`Merchant Dashboard`)
- **Identifikacija poslovnog subjekta:** Prikaz i validacija zvaničnih podataka trgovca prilagođenih bh. propisima — naziv firme, sjedište/grad, **JIB** (13 cifara), **IBAN** transakcijski račun (`BA` + 18 cifara po ISO 13616 standardu) i ugovorena stopa provizije BHPay platforme.
- **Finansijski pregled u realnom vremenu (`MerchantService`):** Automatsko ažuriranje bruto prometa, odbijene provizije platnog procesora i neto iznosa za isplatu trgovcu nakon prolaska potvrđenih (`PLACENO`) narudžbi.
- **Upravljanje ponudom:** Pregled aktivnih proizvoda trgovca i dodavanje novih artikala kroz web interfejs (`+ Dodaj proizvod`).
- **Praćenje pristiglih narudžbi:** Svaki trgovac na svom panelu (`/merchant/dashboard`) vidi isključivo narudžbe koje se odnose na njegove proizvode.

## Tok rada aplikacije (End-to-End scenarij)

1. Korisnik pristupa početnoj stranici aplikacije i pregleda ponudu domaćih proizvoda po kategorijama.
2. Prijavljuje se na sistem kao **kupac** (ili kreira novi korisnički nalog) i dodaje željene proizvode u korpu.
3. Prelazi na proces naplate (`Checkout`), bira ili unosi podatke kartice u **BHPay** simulator plaćanja i po potrebi potvrđuje **3D Secure OTP** kod.
4. Sistem validira karticu, bilježi `PaymentTransaction`, označava narudžbu kao plaćenu (`PLACENO`) i prikazuje elektronsku potvrdu o plaćanju.
5. Nakon prijave na nalog odgovarajućeg **trgovca**, na `/merchant/dashboard` panelu odmah se prikazuju pristigla narudžba, ažurirani promet, obračunata provizija i neto zarada.

## Testni podaci za prijavu i plaćanje

- **Testni nalozi (lozinka za sve: `123456`):**
    - Kupac: `kupac@bhpay.ba`
    - Trgovci: `trgovac@bhpay.ba` (2.50%), `trgovac2@bhpay.ba` (2.20%), `trgovac3@bhpay.ba` (3.00%), `trgovac4@bhpay.ba` (1.90%),`trgovac5@bhpay.ba` (2.40%), `trgovac6@bhpay.ba` (2.10%)
- **Testne platne kartice:**
    - Odobreno (Visa): `4532 0151 1283 0366`
    - Odobreno (Mastercard): `5425 2334 3010 9903`
    - Odbijeno — nedovoljno sredstava (Kod 51): `4532 0151 1283 0002`
    - Odbijeno — blokirana kartica (Kod 05): `4532 0151 1281 9997`
    - 3D Secure OTP kod (za iznose iznad 15.00 KM): `123456`

## Konfiguracija PayPal Sandbox plaćanja

Aplikacija koristi **PayPal Orders v2 Sandbox API** za obradu plaćanja u EUR valuti. Osjetljivi API ključevi nisu pohranjeni u izvornom kodu, već se učitavaju putem environment varijabli:

* `PAYPAL_CLIENT_ID` – Client ID sa PayPal Developer Sandbox aplikacije (US Merchant nalog)
* `PAYPAL_CLIENT_SECRET` – Secret ključ sa PayPal Developer Sandbox aplikacije

### Pokretanje u IntelliJ IDEA
1. Otvorite **Run / Debug Configurations** za `BhPayApplication`.
2. U polje **Environment variables** unesite:
   `PAYPAL_CLIENT_ID=nas_client_id;PAYPAL_CLIENT_SECRET=nas_kljuc`
3. Pokrenite aplikaciju i prilikom plaćanja prijavite se sa testnim kupcem (**US Personal** Sandbox račun. U našem slučaju je to `bhpay@placanje.ba`).


## Tehnologije, testiranje i pokretanje

- **Backend i baza:** Java 27, Spring Boot 4.1.2 (Spring Web, Spring Data JPA), H2 baza podataka sa automatskom inicijalizacijom podataka (`MerchantDataInitializer`, `ProductDataInitializer`, `UserDataInitializer`).
- **Frontend:** Thymeleaf, HTML5, CSS3.
- **Testiranje i CI/CD:** JUnit 5 i Mockito (`PaymentGatewayServiceTest`, `MerchantServiceTest`, `BhPayApplicationTests`), uz **GitHub Actions** CI workflow (`.github/workflows/ci.yml`) koji automatski pokreće testove i build na Ubuntu i Windows okruženju.

**Lokalno pokretanje:**
1. Klonirati repozitorij: `git clone https://github.com/University-of-Zenica/EP2627-Tim4.git` i ući u folder projekta (`cd EP2627-Tim4`).
2. Pokrenuti aplikaciju putem terminala komandom `./mvnw spring-boot:run` (ili `.\mvnw.cmd spring-boot:run` na Windowsu) ili direktno iz **IntelliJ IDEA** okruženja.
3. Otvoriti aplikaciju u web pregledniku na adresi `http://localhost:8080`.

### Pristup H2 bazi podataka (H2 Console)
Dok je aplikacija pokrenuta, pregled stanja baze podataka (narudžbe, platne transakcije, statusi plaćanja i poruke grešaka) dostupan je putem web konzole:
- **URL:** `http://localhost:8080/h2-console`
- **JDBC URL:** `jdbc:h2:mem:testdb`
- **User Name:** `sa`
- **Password:** *(ostaviti prazno)*
