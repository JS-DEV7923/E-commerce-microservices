package com.ecommerce.order.service;

import com.ecommerce.order.dto.OrderRequest;
import com.ecommerce.order.dto.ProductResponse;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.client.ProductClient;
import com.ecommerce.order.client.InventoryClient;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;

@Service
public class OrderService {

  private final OrderRepository orderRepository;
  private final ProductClient productClient;
  private final InventoryClient inventoryClient;
  private final IdempotencyService idempotencyService;

  public OrderService(
      OrderRepository orderRepository,
      ProductClient productClient,
      InventoryClient inventoryClient,
      IdempotencyService idempotencyService) {

    this.orderRepository = orderRepository;
    this.productClient = productClient;
    this.inventoryClient = inventoryClient;
    this.idempotencyService = idempotencyService;
  }

  public Order createOrder(OrderRequest request, String key) {

    // Step 1: Generate request fingerprint
    String requestHash = RequestHashUtil.generateHash(request);

    // Step 2: Try to claim the key
    IdempotencyRecord record;
    boolean newlyClaimed = false;

    try {
      record = idempotencyService.claim(
          key,
          requestHash,
          request.productId(),
          request.quantity());
      newlyClaimed = true;

    } catch (DataIntegrityViolationException ex) {

      // Another request already claimed this key
      record = idempotencyService.findByKey(key)
          .orElseThrow(() -> ex);
    }

    // Step 3: Verify that the key belongs to this request
    if (!record.getRequestHash().equals(requestHash)) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "Idempotency key was used with a different request.");
    }

    // Step 4: Handle previously completed requests
    if (!newlyClaimed) {

      if (record.getStatus() == IdempotencyStatus.COMPLETED) {
        return orderRepository.findById(record.getOrderId())
            .orElseThrow(() -> new IllegalStateException(
                "Completed order record has no matching order."));
      }

      if (record.getStatus() == IdempotencyStatus.PROCESSING) {
        throw new ResponseStatusException(
            HttpStatus.CONFLICT,
            "This order request is already being processed.");
      }

      throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "This idempotency key belongs to a failed request. "
              + "Use a new key to submit a new order.");
    }

    // Step 5: Execute the new order workflow
    return executeNewOrder(request, key, record);
  }

  private Order executeNewOrder(
      OrderRequest request,
      String key,
      IdempotencyRecord record) {

    ProductResponse product;

    try {
      product = productClient.getProductById(request.productId());

    } catch (RuntimeException ex) {
      idempotencyService.markFailed(record.getId());
      throw ex;
    }

    // Step 6: Reserve inventory using the persisted reservation ID
    try {
      inventoryClient.reserveStock(
          request.productId(),
          record.getReservationId(),
          request.quantity());

    } catch (RestClientResponseException ex) {

      // A downstream 4xx response is a definitive rejection
      if (ex.getStatusCode().is4xxClientError()) {
        idempotencyService.markFailed(record.getId());
      }

      // A timeout or server error may have an ambiguous outcome.
      // Keep PROCESSING so a recovery mechanism can inspect it later.
      throw ex;

    } catch (RuntimeException ex) {

      // The reservation outcome may be unknown.
      // Do not blindly retry or mark the record FAILED.
      throw ex;
    }

    // Step 7: Construct the order
    BigDecimal totalPrice = product.price().multiply(
        BigDecimal.valueOf(request.quantity()));

    Order order = new Order(
        product.id(),
        product.name(),
        product.price(),
        request.quantity(),
        totalPrice,
        key);

    // Step 8: Persist order and complete idempotency record
    try {
      return idempotencyService.completeOrder(
          record.getId(),
          order);

    } catch (RuntimeException ex) {

      // The reservation was confirmed, so compensate if order saving fails.
      try {
        inventoryClient.releaseStock(
            request.productId(),
            record.getReservationId(),
            request.quantity());

        idempotencyService.markFailed(record.getId());

      } catch (RuntimeException compensationException) {
        ex.addSuppressed(compensationException);
        // Keep PROCESSING for later recovery.
      }

      throw ex;
    }
  }
}

/*
 * FUNCTION createOrder(request, idempotencyKey):
 * 
 * hash = SHA256(request.productId + ":" + request.quantity)
 * 
 * // --- 1. CLAIM ---
 * TRY:
 * record = INSERT INTO idempotency(key, hash, reservationId=randomUUID(),
 * status=PENDING)
 * isNew = TRUE
 * CATCH unique_violation_on_key:
 * record = SELECT * FROM idempotency WHERE key = idempotencyKey
 * isNew = FALSE
 * 
 * // --- 2. MISUSE CHECK ---
 * IF record.hash != hash:
 * THROW 409 "Key used with different request"
 * 
 * // --- 3. REPLAY CHECK ---
 * IF isNew == FALSE:
 * IF record.status == COMPLETED:
 * RETURN SELECT * FROM orders WHERE id = record.orderId // no re-work
 * ELSE IF record.status == PROCESSING:
 * THROW 409 "Already being processed"
 * ELSE // FAILED
 * THROW 409 "Use new key"
 * 
 * // --- 4. NEW WORKFLOW ---
 * RETURN executeNewOrder(request, key, record)
 * 
 * 
 * FUNCTION executeNewOrder(request, key, record):
 * 
 * TRY:
 * product = GET product-service /products/{id}
 * EXCEPT fail:
 * UPDATE idempotency SET status=FAILED WHERE id=record.id
 * THROW
 * 
 * TRY:
 * POST inventory-service /{id}/reserve {reservationId=record.reservationId,
 * qty}
 * EXCEPT 4xx (e.g. 409, 400): // definite reject, stock not reserved
 * UPDATE idempotency SET status=FAILED
 * THROW
 * EXCEPT 5xx / timeout: // ambiguous, may have reserved
 * // LEAVE as PROCESSING for manual recovery, do NOT mark FAILED
 * THROW
 * 
 * total = product.price * request.quantity
 * order = BUILD Order(product, qty, total, key)
 * 
 * TRY:
 * BEGIN TX:
 * INSERT order
 * UPDATE idempotency SET orderId=order.id, status=COMPLETED
 * RETURN order
 * EXCEPT fail: // stock already deducted, must undo
 * TRY:
 * POST inventory-service /{id}/release {reservationId, qty} // compensate
 * UPDATE idempotency SET status=FAILED
 * EXCEPT compensation_fail:
 * // LEAVE as PROCESSING for retry worker
 * THROW
 */