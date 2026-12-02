package com.ecommerce.order.service;

import com.ecommerce.order.client.ProductClient;
import com.ecommerce.order.client.InventoryClient;

import com.ecommerce.order.dto.OrderRequest;
import com.ecommerce.order.dto.ProductResponse;
import com.ecommerce.order.dto.InventoryResponse;

import com.ecommerce.order.model.Order;
import com.ecommerce.order.repository.OrderRepository;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductClient productClient;
    private final InventoryClient inventoryClient;

    public OrderService(
            OrderRepository orderRepository,
            ProductClient productClient,
            InventoryClient inventoryClient) {

        this.orderRepository = orderRepository;
        this.productClient = productClient;
        this.inventoryClient = inventoryClient;
    }

    public Order createOrder(OrderRequest request) {

        // Step 1: Retrieve product information
        ProductResponse product = productClient.getProductById(request.productId());

        // Step 2: Reserve inventory
        InventoryResponse inventory = inventoryClient.reserveStock(
                request.productId(),
                request.quantity());

        // Step 3: Calculate total price
        BigDecimal totalPrice = product.price().multiply(
                BigDecimal.valueOf(request.quantity()));

        // Step 4: Create order
        Order order = new Order(
                product.id(),
                product.name(),
                product.price(),
                request.quantity(),
                totalPrice);

        // Step 5: Save order
        return orderRepository.save(order);
    }
}