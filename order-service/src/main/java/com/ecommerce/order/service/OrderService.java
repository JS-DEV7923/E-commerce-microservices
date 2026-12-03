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
import java.util.UUID;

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

                // Step 1: Fetch product details
                ProductResponse product = productClient.getProductById(request.productId());

                UUID reservationId = UUID.randomUUID();

                // Step 2: Reserve inventory
                inventoryClient.reserveStock(
                                request.productId(),
                                reservationId,
                                request.quantity());

                // Step 3: Construct the order
                BigDecimal totalPrice = product.price().multiply(
                                BigDecimal.valueOf(request.quantity()));

                Order order = new Order(
                                product.id(),
                                product.name(),
                                product.price(),
                                request.quantity(),
                                totalPrice);

                // Step 4: Save order; compensate if saving fails
                try {
                        return orderRepository.save(order);

                } catch (RuntimeException ex) {

                        // Step 5: Release previously reserved inventory
                        try {
                                inventoryClient.releaseStock(
                                                request.productId(),
                                                reservationId,
                                                request.quantity());

                        } catch (RuntimeException compensationException) {
                                ex.addSuppressed(compensationException);
                        }

                        throw ex;
                }
        }
}