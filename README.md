# BHPay - Sistem za kartično plaćanje za BiH trgovce

## Opis teme projekta
Ovaj projekat predstavlja rješenje za elektronsko poslovanje i online naplatu prilagođeno potrebama domaćih trgovaca na tržištu Bosne i Hercegovine. 

Osnovni cilj aplikacije je simulacija savremenog sistema kartičnog plaćanja u e-trgovini. 
Sistem omogućava kupcima siguran odabir domaćih proizvoda, unos potrebnih podataka i provođenje procesa online transakcije, 
dok trgovcima pruža centralizovan pregled i praćenje uspješno realizovanih narudžbi u realnom vremenu. 
Projekat ima za cilj da prikaže praktičnu primjenu digitalnih platnih rješenja i unapređenje poslovanja malih i srednjih preduzeća kroz internet prodaju.

# BHPay — Integracija kartičnog plaćanja za trgovce u BiH

**BHPay** je full-stack e-commerce web aplikacija razvijena u **Spring Boot** okruženju koja simulira domaći platni procesor (*payment gateway*) prilagođen tržištu Bosne i Hercegovine. Platforma povezuje lokalne proizvođače i trgovce (kafa, med, čajevi, tradicionalni bh. specijaliteti) sa kupcima, omogućavajući sigurnu online kupovinu u domaćoj valuti (**KM / BAM**), automatski obračun ugovorene provizije platnog sistema (`2.50%`) te praćenje narudžbi i prometa u realnom vremenu.

## Cilj i arhitektura sistema

U stvarnom okruženju integracija bankovnih payment gateway servisa u BiH zahtijeva produkcijske ugovore, JIB verifikaciju i fiskalizaciju. **BHPay** rješava taj izazov kroz interni simulator platnog procesora (`PaymentGatewayController`, `PaymentTransaction`, `CardDetails`, `TransactionStatus`), koji u potpunosti oponaša tok između internet prodavnice, platnog procesora i računa trgovca. Baza podataka se prilikom pokretanja aplikacije automatski popunjava testnim trgovcima, proizvodima i korisničkim nalozima putem `DataInitializer` komponenti.

## Ključne funkcionalnosti

### 1. Modul za kupce
* **Katalog domaćih proizvoda:** Pregled artikala različitih bosanskohercegovačkih proizvođača uz filtriranje po kategorijama, detaljne opise, prikaz cijena u KM i jasno naznačenog trgovca.
* **Autentifikacija i korisničke uloge:** Registracija i prijava korisnika sa odvojenim pravima pristupa za kupce i trgovce (`AuthController`).
* **Korpa za kupovinu (`ShoppingCart`):** Dodavanje proizvoda u korpu (uz očuvanje pozicije skrola na stranici), izmjena količine, pregled pojedinačnih i ukupnih iznosa te pregled od kojeg trgovca se artikli kupuju.
* **Simulacija kartičnog plaćanja (`CheckoutController` i `PaymentGatewayController`):** Unos podataka platne kartice (broj kartice, vlasnik, datum isteka, CVV), validacija unosa i obrada transakcije uz evidentiranje statusa (`ODOBRENO` ili `ODBIJENO`).
* **Moje narudžbe:** Pregled kompletnog istorijata uspješno realizovanih narudžbi i detalja transakcija.

### 2. Modul za trgovce (`Merchant Dashboard`)
* **Identifikacija poslovnog subjekta:** Prikaz zvaničnih podataka trgovca prilagođenih bh. propisima — naziv firme, sjedište/grad, **JIB** (Jedinstveni identifikacioni broj), **IBAN** transakcijski račun i stopa provizije BHPay platforme (`2.50%`).
* **Finansijski pregled u realnom vremenu (`MerchantService`):** Automatsko ažuriranje ukupnog bruto prometa, iznosa odbijene provizije platnog procesora i neto iznosa spremnog za isplatu trgovcu odmah nakon prolaska kartične transakcije.
* **Upravljanje ponudom:** Pregled aktivnih proizvoda trgovca i mogućnost dodavanja novih artikala direktno kroz korisnički interfejs (`+ Dodaj proizvod`).
* **Praćenje pristiglih narudžbi:** Svaki trgovac na svom panelu (`/merchant/dashboard`) vidi isključivo narudžbe koje se odnose na njegove proizvode.

## Tok rada aplikacije (End-to-End scenarij)

1. Korisnik pristupa početnoj stranici aplikacije i pregleda ponudu domaćih proizvoda po kategorijama.
2. Prijavljuje se na sistem kao **kupac** (ili kreira novi korisnički nalog) i dodaje željene proizvode u korpu.
3. Prelazi na proces naplate (`Checkout`), unosi podatke kartice u **BHPay** simulator plaćanja i potvrđuje transakciju.
4. Sistem validira karticu, bilježi `PaymentTransaction`, kreira narudžbu (`Order`) i prikazuje potvrdu o uspješnom plaćanju (vidljivu u sekciji *Moje narudžbe*).
5. Nakon odjave kupca i prijave na nalog odgovarajućeg **trgovca**, na `/merchant/dashboard` panelu odmah se prikazuju pristigla narudžba, ažurirani promet, obračunata provizija od `2.50%` i neto zarada.

## Tehnologije i pokretanje

* **Backend i baza:** Java, Spring Boot (Spring Web, Spring Data JPA), H2 / MySQL baza podataka sa automatskom inicijalizacijom podataka (`MerchantDataInitializer`, `ProductDataInitializer`, `UserDataInitializer`).
* **Frontend:** Thymeleaf, HTML5, CSS3.
* **Alati:** Maven, Git i GitHub.

**Lokalno pokretanje:**
1. Klonirati repozitorij: `git clone https://github.com/University-of-Zenica/EP2627-Tim4.git` i ući u folder projekta (`cd BHPay`).
2. Pokrenuti aplikaciju putem terminala komandom `./mvnw spring-boot:run` ili direktno iz **IntelliJ IDEA** okruženja.
3. Otvoriti aplikaciju u web pregledniku na adresi `http://localhost:8080`.

