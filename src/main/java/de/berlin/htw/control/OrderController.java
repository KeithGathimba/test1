package de.berlin.htw.control;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import de.berlin.htw.boundary.dto.Item;
import de.berlin.htw.boundary.dto.Order;
import de.berlin.htw.boundary.dto.Orders;
import de.berlin.htw.entity.dao.OrderRepository;
import de.berlin.htw.entity.dao.UserRepository;
import de.berlin.htw.entity.dto.OrderEntity;
import de.berlin.htw.entity.dto.UserEntity;

import java.util.ArrayList;
import java.util.List;

@Dependent
public class OrderController {

    @Inject
    OrderRepository orderRepository;

    @Inject
    UserRepository userRepository;

    public Orders getOrders(String userName) {
        UserEntity user = userRepository.findByName(userName);

        List<OrderEntity> orderEntities = orderRepository.findOrdersByUser(user);

        List<Order> orderList = new ArrayList<>();
        for (OrderEntity orderEntity : orderEntities) {
            Order order = new Order();
            order.setTotal(orderEntity.getTotal());

            List<Item> items = new ArrayList<>();
            for (var itemEntity : orderEntity.getItems()) {
                Item item = new Item();
                item.setProductId(itemEntity.getProductId());
                item.setProductName(itemEntity.getProductName());
                item.setPrice(itemEntity.getPrice());
                item.setCount(itemEntity.getCount());
                items.add(item);
            }
            order.setItems(items);
            orderList.add(order);
        }

        Orders orders = new Orders();
        orders.setOrders(orderList);
        orders.setBalance(user.getBalance());
        return orders;
    }
}
