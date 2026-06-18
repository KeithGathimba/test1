package de.berlin.htw.control;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import de.berlin.htw.boundary.dto.Basket;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import io.quarkus.redis.datasource.keys.KeyCommands;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.berlin.htw.boundary.dto.Item;
import de.berlin.htw.boundary.dto.Order;
import de.berlin.htw.entity.dao.OrderRepository;
import de.berlin.htw.entity.dto.OrderEntity;
import de.berlin.htw.entity.dto.OrderItemEntity;
import de.berlin.htw.entity.dto.UserEntity;
import de.berlin.htw.entity.dao.UserRepository;

/**
 * @author Alexander Stanik [alexander.stanik@htw-berlin.de]
 */
@Dependent
public class BasketController {

    @Inject
    protected RedisDataSource redisDS;

    @Inject
    protected UserRepository userRepository;

    @Inject
    protected OrderRepository orderRepository;

    @Inject
    protected ObjectMapper objectMapper; // Für die JSON-Konvertierung

    // Key: basket:{userId}, Field: productId, Value: Item als JSON-String
    protected HashCommands<String, String, String> hashCommands;
    // Für die TTL-Steuerung (Ablaufzeit) und das Löschen des gesamten Keys
    protected KeyCommands<String> keyCommands;

    @PostConstruct
    protected void init() {
        this.hashCommands = redisDS.hash(String.class);
        this.keyCommands = redisDS.key();
    }

    private String buildRedisKey(String userId) {
        return "basket:" + userId;
    }


    // Hilfsmethode: Berechnet aktuelle Gesamtsumme aller Items
    private float calculateCurrentTotal(Map<String, String> rawItems) {
        float total = 0.0f;
        for (String jsonValue : rawItems.values()) {
            try {
                Item item = objectMapper.readValue(jsonValue, Item.class);
                if (item.getPrice() != null && item.getCount() != null) {
                    total += item.getPrice() * item.getCount();
                }
            } catch (JsonProcessingException ignored) {
                //  Im Fehlerfall einfach dieses Item ignorieren (z.B. ungültiges JSON)
            }
        }
        return total;
    }

    /**
     * Hilfsmethode: Holt alle Einträge aus dem Redis-Hash eines Nutzers,
     * konvertiert sie in Java-Objekte und legt einen Warenkorb an.
     */
    private Basket buildBasketResponse(String userId) {
        String redisKey = buildRedisKey(userId);
        Map<String, String> rawItems = hashCommands.hgetall(redisKey);

        // Befüllen der itemList aus Redis
        List<Item> itemList = new ArrayList<>();
        for (String jsonValue : rawItems.values()) {
            try {
                Item item = objectMapper.readValue(jsonValue, Item.class);
                itemList.add(item);
            } catch (JsonProcessingException e) {
                // Einzelnes ungültiges JSON ignorieren, damit nicht
                // der gesamte Warenkorb für den User blockiert ist.
            }
        }

        float total = calculateCurrentTotal(rawItems);

        // Guthaben des Users abfragen
        UserEntity user = userRepository.findByName(userId);
        if (user == null) {
            throw new WebApplicationException("Benutzer nicht gefunden", Response.Status.NOT_FOUND);
        }
        float startBalance = user.getBalance();

        // Basket-Objekt erstellen und befüllen
        Basket basket = new Basket();
        basket.setItems(itemList);
        basket.setTotal(total);
        basket.setRemainingBalance(startBalance - total);

        return basket;
    }

    public Basket getBasket(String userId) {
        return buildBasketResponse(userId);
    }

    @Transactional
    public Order checkout(String userId) {
        String redisKey = buildRedisKey(userId);
        Map<String, String> rawItems = hashCommands.hgetall(redisKey);

        if (rawItems.isEmpty()) {
            throw new WebApplicationException("Warenkorb ist leer", Response.Status.BAD_REQUEST);
        }

        UserEntity user = userRepository.findByName(userId);
        if (user == null) {
            throw new WebApplicationException("Benutzer nicht gefunden", Response.Status.NOT_FOUND);
        }

        float total = calculateCurrentTotal(rawItems);

        // Bestellung anlegen
        OrderEntity orderEntity = new OrderEntity();
        orderEntity.setUser(user);
        orderEntity.setTotal(total);

        List<OrderItemEntity> itemEntities = new ArrayList<>();
        List<Item> itemList = new ArrayList<>();

        for (String jsonValue : rawItems.values()) {
            try {
                Item item = objectMapper.readValue(jsonValue, Item.class);

                OrderItemEntity itemEntity = new OrderItemEntity();
                itemEntity.setOrder(orderEntity);
                itemEntity.setProductId(item.getProductId());
                itemEntity.setProductName(item.getProductName());
                itemEntity.setPrice(item.getPrice());
                itemEntity.setCount(item.getCount());
                itemEntities.add(itemEntity);
                itemList.add(item);
            } catch (JsonProcessingException ignored) {
            }
        }

        orderEntity.setItems(itemEntities);
        orderRepository.persistOrder(orderEntity);

        // Guthaben abziehen
        user.setBalance(user.getBalance() - total);

        // Warenkorb leeren
        keyCommands.del(redisKey);

        Order order = new Order();
        order.setItems(itemList);
        order.setTotal(total);
        return order;
    }

    public void clearBasket(String userId) {
        String redisKey = buildRedisKey(userId);
        keyCommands.del(redisKey);
    }

    public Basket addItem(String userId, String productId, Item item) {
        String redisKey = buildRedisKey(userId);

        // 1. 409 Conflict checken
        if (hashCommands.hexists(redisKey, productId)) {
            throw new WebApplicationException("Produkt existiert bereits", Response.Status.CONFLICT);
        }

        // 2. Echte User-Balance aus der DB holen
        UserEntity user = userRepository.findByName(userId);
        if (user == null) {
            throw new WebApplicationException("User nicht gefunden", Response.Status.NOT_FOUND);
        }
        float currentBalance = user.getBalance();

        // 3. Aktuellen Warenkorb-Wert ermitteln
        Map<String, String> rawItems = hashCommands.hgetall(redisKey);
        float currentTotal = calculateCurrentTotal(rawItems);

        // 4. PREPAID-CHECK: Was würde das neue Item kosten?
        float prospectiveTotal = currentTotal + (item.getPrice() * item.getCount());
        if (prospectiveTotal > currentBalance) {
            throw new WebApplicationException(
                    "Ungültige Anfrage: Unzureichendes Prepaid-Guthaben. Erforderlich: " + prospectiveTotal + ", Vorhanden: " + currentBalance,
                    Response.Status.BAD_REQUEST
            );
        }

        // 5. Wenn genügend Guthaben, in Redis speichern
        try {
            item.setProductId(productId);
            String jsonValue = objectMapper.writeValueAsString(item);
            hashCommands.hset(redisKey, productId, jsonValue);
            // 2 Minuten Ablaufzeit erneuern
            keyCommands.expire(redisKey, 120);

            return buildBasketResponse(userId);
        } catch (JsonProcessingException e) {
            throw new WebApplicationException("Fehler beim Speichern", Response.Status.INTERNAL_SERVER_ERROR);
        }
    }

    public Basket removeItem(String userId, String productId) {
        String redisKey = buildRedisKey(userId);

        // 404 Not Found: Wenn das Produkt nicht im Warenkorb ist
        if (!hashCommands.hexists(redisKey, productId)) {
            throw new WebApplicationException("Produkt nicht im Warenkorb gefunden", Response.Status.NOT_FOUND);
        }

        hashCommands.hdel(redisKey, productId);

        // 2 Minuten Ablaufzeit erneuern (Änderung durchgeführt!)
        keyCommands.expire(redisKey, 120);

        return buildBasketResponse(userId);
    }

    public Basket changeCount(String userId, String productId, Item incomingItem) {
        String redisKey = buildRedisKey(userId);

        // 1. 404 Checken
        if (!hashCommands.hexists(redisKey, productId)) {
            throw new WebApplicationException("Produkt nicht gefunden", Response.Status.NOT_FOUND);
        }

        // 2. Echte User-Balance aus der DB holen
        UserEntity user = userRepository.findByName(userId);
        float currentBalance = user.getBalance();

        try {
            // 3. Altes Item aus Redis laden, um den alten Preis/Anzahl zu sehen
            String existingJson = hashCommands.hget(redisKey, productId);
            Item existingItem = objectMapper.readValue(existingJson, Item.class);

            // 4. Gesamten aktuellen Warenkorbwert berechnen
            Map<String, String> rawItems = hashCommands.hgetall(redisKey);
            float currentTotal = calculateCurrentTotal(rawItems);

            // 5. PREPAID-CHECK: Neuen hypothetischen Gesamtwert berechnen
            // Wir ziehen den alten Preis dieses Items ab und rechnen den neuen Preis hinzu
            float totalWithoutOldItem = currentTotal - (existingItem.getPrice() * existingItem.getCount());
            float prospectiveTotal = totalWithoutOldItem + (existingItem.getPrice() * incomingItem.getCount());

            if (prospectiveTotal > currentBalance) {
                throw new WebApplicationException(
                        "Ungültige Anfrage: Erhöhung der Anzahl überschreitet Prepaid-Guthaben.",
                        Response.Status.BAD_REQUEST
                );
            }

            // 6. Erst jetzt updaten, da Guthaben ausreicht
            existingItem.setCount(incomingItem.getCount());
            String updatedJson = objectMapper.writeValueAsString(existingItem);
            hashCommands.hset(redisKey, productId, updatedJson);
            keyCommands.expire(redisKey, 120);

            return buildBasketResponse(userId);
        } catch (JsonProcessingException e) {
            throw new WebApplicationException("Fehler beim Aktualisieren", Response.Status.INTERNAL_SERVER_ERROR);
        }
    }
}
