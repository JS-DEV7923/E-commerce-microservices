package com.ecommerce.inventory.controller;

import com.ecommerce.inventory.dto.InventoryRequest;
import com.ecommerce.inventory.model.Inventory;
import com.ecommerce.inventory.service.InventoryService;

import jakarta.validation.Valid;
import com.ecommerce.inventory.dto.ReservationRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public ResponseEntity<List<Inventory>> getAllInventory() {
        return ResponseEntity.ok(inventoryService.getAllInventory());
    }

    @GetMapping("/{productId}")
    public ResponseEntity<Inventory> getInventoryByProductId(
            @PathVariable Long productId) {

        Inventory inventory = inventoryService.getInventoryByProductId(productId);

        if (inventory == null) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(inventory);
    }

    @PostMapping
    public ResponseEntity<Inventory> createInventory(
            @Valid @RequestBody InventoryRequest request) {

        Inventory inventory = inventoryService.createInventory(request);

        return ResponseEntity.status(HttpStatus.CREATED).body(inventory);
    }

    @PostMapping("/{productId}/reserve")
    public ResponseEntity<Inventory> reserveStock(
            @PathVariable Long productId,
            @Valid @RequestBody ReservationRequest request) {

        Inventory inventory = inventoryService.reserveStock(
                productId,
                request.quantity());

        return ResponseEntity.ok(inventory);
    }

    @PostMapping("/{productId}/release")
    public ResponseEntity<Inventory> releaseStock(
            @PathVariable Long productId,
            @Valid @RequestBody ReservationRequest request) {

        Inventory inventory = inventoryService.releaseStock(
                productId,
                request.quantity());

        return ResponseEntity.ok(inventory);
    }
}