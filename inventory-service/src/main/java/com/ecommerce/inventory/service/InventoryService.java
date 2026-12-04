package com.ecommerce.inventory.service;

import com.ecommerce.inventory.dto.InventoryRequest;
import com.ecommerce.inventory.model.Inventory;
import com.ecommerce.inventory.repository.InventoryRepository;

import com.ecommerce.inventory.model.Reservation;
import com.ecommerce.inventory.model.ReservationStatus;
import com.ecommerce.inventory.repository.ReservationRepository;
import com.ecommerce.inventory.dto.ReservationRequest;

import com.ecommerce.inventory.exception.InventoryNotFoundException;
import com.ecommerce.inventory.exception.InsufficientStockException;

import org.springframework.transaction.annotation.Transactional;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final ReservationRepository reservationRepository;

    public InventoryService(
            InventoryRepository inventoryRepository,
            ReservationRepository reservationRepository) {

        this.inventoryRepository = inventoryRepository;
        this.reservationRepository = reservationRepository;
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
    public Inventory reserveStock(
            Long productId,
            ReservationRequest request) {

        // Lock the inventory row first
        Inventory inventory = inventoryRepository
                .findByProductIdForUpdate(productId)
                .orElseThrow(() -> new InventoryNotFoundException(productId));

        // Check whether this reservation was already processed
        var existing = reservationRepository
                .findByReservationId(request.reservationId());

        if (existing.isPresent()) {
            Reservation reservation = existing.get();

            // Same ID must always represent the same operation
            if (!reservation.getProductId().equals(productId)
                    || !reservation.getQuantity().equals(request.quantity())) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT,
                        "Reservation ID was already used with different details.");
            }

            // A retry of an active reservation must not deduct stock again
            if (reservation.getStatus() == ReservationStatus.RESERVED) {
                return inventory;
            }

            // A released reservation cannot be reused
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "This reservation has already been released.");
        }

        // Check stock availability
        if (inventory.getAvailableQuantity() < request.quantity()) {
            throw new InsufficientStockException(inventory.getProductId());
        }

        // Deduct stock
        inventory.setAvailableQuantity(
                inventory.getAvailableQuantity() - request.quantity());

        inventoryRepository.save(inventory);

        // Persist reservation identity and status
        Reservation reservation = new Reservation(
                request.reservationId(),
                productId,
                request.quantity());

        reservationRepository.save(reservation);

        return inventory;
    }

    @Transactional
    public Inventory releaseStock(
            Long productId,
            ReservationRequest request) {

        // Lock inventory row
        Inventory inventory = inventoryRepository
                .findByProductIdForUpdate(productId)
                .orElseThrow(() -> new InventoryNotFoundException(productId));

        // Find the original reservation
        Reservation reservation = reservationRepository
                .findByReservationId(request.reservationId())
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND,
                        "Reservation not found."));

        // Verify that the ID belongs to this exact operation
        if (!reservation.getProductId().equals(productId)
                || !reservation.getQuantity().equals(request.quantity())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Reservation details do not match.");
        }

        // Repeated release must not add stock again
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            return inventory;
        }

        // Restore stock and mark reservation as released
        inventory.setAvailableQuantity(
                inventory.getAvailableQuantity() + reservation.getQuantity());

        reservation.setStatus(ReservationStatus.RELEASED);

        inventoryRepository.save(inventory);
        reservationRepository.save(reservation);

        return inventory;
    }

}
