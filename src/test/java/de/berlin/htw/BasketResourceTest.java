package de.berlin.htw;

import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.ValueCommands;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.quarkus.test.security.TestSecurity;

import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.inject.Inject;
import de.berlin.htw.boundary.dto.Item;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class BasketResourceTest {

    @Inject
    protected RedisDataSource redisDS;
    
    @Test
    void testGetBasket() {
        ValueCommands<String, Integer> countCommands = redisDS.value(Integer.class);
        
        given()
            .log().all()
            .when().header("X-User-Id", "2")
            .get("/basket")
            .then()
            .log().all()
            .statusCode(415);
        
        assertEquals(88, countCommands.get("TODO"));
    }

    // Test ersetzt durch Test 6 weiter unten
    /*
    @Test
    void testAddItem() {
        given()
            .log().all()
            .header("X-User-Id", "3")
            .when()
            .contentType(ContentType.JSON)
            .post("/basket/anyID")
            .then()
            .log().all()
            .statusCode(501);
    }

     */

    @Test
    void testCheckout() {
        given()
            .log().all()
            .when().header("X-User-Id", "4")
            .post("/basket")
            .then()
            .log().all()
            .statusCode(201)
            .header("Location", "http://localhost:8081/hierFehltNoEtwas");
    }

    // Test 1: Produkt-ID aus Item hat ein ungültiges Format
    @Test
    @TestSecurity(user = "test-user", roles = {"user"}) // Simuliert eingeloggten User
    void testAddItemWithInvalidProductId() {
        // Objekt bauen
        Item invalidItem = new Item();
        invalidItem.setProductName("Gültiges Produkt");
        invalidItem.setProductId("123456"); // ungültige Artikelnummer
        invalidItem.setPrice(50.0f);
        invalidItem.setCount(1);

        given()
                .contentType(ContentType.JSON)
                .body(invalidItem)
                .when().header("X-User-Id", "5")
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400) // Erwartet "Bad Request" wegen Validierungsfehler
                .body(containsString("productId")); // Validierung spezifischer Error-Message
    }

    // Test 2: Produkt-ID aus Path hat ein ungültiges Format
    @Test
    @TestSecurity(user = "test-user", roles = {"user"}) // Simuliert eingeloggten User
    void testAddItemWithInvalidProductIdInPath() {
        // Objekt bauen
        Item validItem = new Item();
        validItem.setProductName("Gültiges Produkt");
        validItem.setProductId("1-2-3-4-5-6"); // gültige Artikelnummer
        validItem.setPrice(50.0f);
        validItem.setCount(1);

        given()
                .contentType(ContentType.JSON)
                .header("X-User-Id", "5")
                .body(validItem)
                .when()
                .post("/basket/123456") // ungültige Artikelnummer
                .then()
                .statusCode(400) // Erwartet "Bad Request" wegen Validierungsfehler
                .body(containsString("productId")); // Validierung spezifischer Error-Message
    }

    // Test 3: Produktname ist zu lang
    @Test
    @TestSecurity(user = "test-user", roles = {"user"})
    void testAddItemWithTooLongProductName() {
        // Erstellt einen String mit 256 Zeichen
        String longName = "a".repeat(256);

        // Objekt bauen
        Item invalidItem = new Item();
        invalidItem.setProductName(longName); // max. Zeichen überschritten
        invalidItem.setProductId("1-2-3-4-5-6");
        invalidItem.setPrice(50.0f);
        invalidItem.setCount(1);

        given()
                .contentType(ContentType.JSON)
                .header("X-User-Id", "5")
                .body(invalidItem)
                .when()
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400)
                .body(containsString("productName"));
    }

    // Test 4: Preis ist zu niedrig
    @Test
    @TestSecurity(user = "test-user", roles = {"user"})
    void testAddItemWithPriceTooLow() {
        // Objekt bauen
        Item invalidItem = new Item();
        invalidItem.setProductName("Zu günstiges Produkt");
        invalidItem.setProductId("1-2-3-4-5-6");
        invalidItem.setPrice(9.99f); // <10
        invalidItem.setCount(1);

        given()
                .contentType(ContentType.JSON)
                .header("X-User-Id", "5")
                .body(invalidItem)
                .when()
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400)
                .body(containsString("price"));
    }

    // Test 5: Preis ist zu hoch
    @Test
    @TestSecurity(user = "test-user", roles = {"user"})
    void testAddItemWithPriceTooHigh() {
        // Objekt bauen
        Item invalidItem = new Item();
        invalidItem.setProductName("Zu teures Produkt");
        invalidItem.setProductId("1-2-3-4-5-6");
        invalidItem.setPrice(100.01f); // >100
        invalidItem.setCount(1);

        given()
                .contentType(ContentType.JSON)
                .header("X-User-Id", "5")
                .body(invalidItem)
                .when()
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400)
                .body(containsString("price"));
    }

    // Test 6: Ein gültiger Request zum Hinzufügen eines Items
    @Test
    @TestSecurity(user = "test-user", roles = {"user"})
    void testAddItemWithValidItem() {
        // Objekt bauen
        Item validItem = new Item();
        validItem.setProductName("Gültiges Produkt");
        validItem.setProductId("1-2-3-4-5-6");
        validItem.setPrice(75.50f);
        validItem.setCount(2);

        given()
                .contentType(ContentType.JSON)
                .header("X-User-Id", "5")
                .body(validItem)
                .when()
                .post("/basket/1-2-3-4-5-6")
                .then()
                // Hier wird aktuell 501 (NOT_IMPLEMENTED) erwartet,
                // da die Methode noch nicht implementiert ist.
                // Später sollte hier 201 (CREATED) stehen.
                .statusCode(501);
    }
}