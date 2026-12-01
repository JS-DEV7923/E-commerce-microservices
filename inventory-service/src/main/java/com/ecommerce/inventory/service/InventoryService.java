package com.ecommerce.inventory.service;

import com.ecommerce.inventory.dto.InventoryRequest;
import com.ecommerce.inventory.model.Inventory;
import com.ecommerce.inventory.repository.InventoryRepository;

import com.ecommerce.inventory.exception.InventoryNotFoundException;
import com.ecommerce.inventory.exception.InsufficientStockException;

import org.springframework.transaction.annotation.Transactional;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;

    public InventoryService(InventoryRepository inventoryRepository) {
        this.inventoryRepository = inventoryRepository;
    }

    public List<Inventory> getAllInventory() {
        return inventoryRepository.findAll();
    }

    public Inventory getInventoryByProductId(Long productId) {
        return inventoryRepository.findByProductId(productId)
                .orElse(null);
    }

    public Inventory createInventory(InventoryRequest request) {

        if (inventoryRepository.findByProductId(request.productId()).isPresent()) {
            throw new IllegalArgumentException(
                    "Inventory already exists for product ID: " + request.productId());
        }

        Inventory inventory = new Inventory(
                request.productId(),
                request.availableQuantity());

        return inventoryRepository.save(inventory);
    }

    @Transactional
    public Inventory reserveStock(Long productId, Integer quantity) {

        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException(
                    "Reservation quantity must be greater than zero");
        }

        Inventory inventory = inventoryRepository
                .findByProductIdForUpdate(productId)
                .orElseThrow(() -> new InventoryNotFoundException(productId));

        if (inventory.getAvailableQuantity() < quantity) {
            throw new InsufficientStockException(productId);
        }

        inventory.setAvailableQuantity(
                inventory.getAvailableQuantity() - quantity);

        return inventoryRepository.save(inventory);
    }

    @Transactional
    public Inventory releaseStock(Long productId, Integer quantity) {

        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException(
                    "Release quantity must be greater than zero");
        }

        Inventory inventory = inventoryRepository
                .findByProductIdForUpdate(productId)
                .orElseThrow(() -> new InventoryNotFoundException(productId));

        inventory.setAvailableQuantity(
                inventory.getAvailableQuantity() + quantity);

        return inventoryRepository.save(inventory);
    }

}
