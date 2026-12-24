package com.ecommerce.order.service;

import com.ecommerce.order.dto.OrderRequest;
import com.ecommerce.order.dto.PaymentRequest;
import com.ecommerce.order.dto.PaymentResponse;
import com.ecommerce.order.dto.ProductResponse;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.model.IdempotencyStatus;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.client.ProductClient;
import com.ecommerce.order.client.InventoryClient;
import com.ecommerce.order.client.PaymentClient;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClientResponseException;

import io.github.resilience4j.ratelimiter.RequestNotPermitted;

import java.math.BigDecimal;

@Service
public class OrderService {

  private final OrderRepository orderRepository;
  private final ProductClient productClient;
  private final InventoryClient inventoryClient;
  private final PaymentClient paymentClient;
  private final IdempotencyService idempotencyService;
  private final String paymentCurrency;

  public OrderService(
      OrderRepository orderRepository,
      ProductClient productClient,
      InventoryClient inventoryClient,
      PaymentClient paymentClient,
      IdempotencyService idempotencyService,
      @Value("${orders.payment.currency:INR}") String paymentCurrency) {

    this.orderRepository = orderRepository;
    this.productClient = productClient;
    this.inventoryClient = inventoryClient;
    this.paymentClient = paymentClient;
    this.idempotencyService = idempotencyService;
    this.paymentCurrency = paymentCurrency;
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

      if (record.getStatus() == IdempotencyStatus.PROCESSING
          || record.getStatus() == IdempotencyStatus.RESERVATION_PENDING
          || record.getStatus() == IdempotencyStatus.INVENTORY_RESERVED
          || record.getStatus() == IdempotencyStatus.PAYMENT_PENDING
          || record.getStatus() == IdempotencyStatus.PAYMENT_AUTHORIZED
          || record.getStatus() == IdempotencyStatus.COMPENSATION_PENDING) {

        throw new ResponseStatusException(
            HttpStatus.CONFLICT,
            "This order workflow is in progress or requires recovery. "
                + "Do not submit it with a new idempotency key.");
      }

      if (record.getStatus() == IdempotencyStatus.COMPENSATED
          || record.getStatus() == IdempotencyStatus.FAILED) {

        throw new ResponseStatusException(
            HttpStatus.CONFLICT,
            "This order workflow has terminated. "
                + "Use a new idempotency key to submit another order.");
      }
    }

    /*
     * if (!newlyClaimed) {
     * 
     * if (record.getStatus() == IdempotencyStatus.COMPLETED) {
     * return orderRepository.findById(record.getOrderId())
     * .orElseThrow(() -> new IllegalStateException(
     * "Completed order record has no matching order."));
     * }
     * 
     * if (record.getStatus() == IdempotencyStatus.PROCESSING) {
     * throw new ResponseStatusException(
     * HttpStatus.CONFLICT,
     * "This order request is already being processed.");
     * }
     * 
     * throw new ResponseStatusException(
     * HttpStatus.CONFLICT,
     * "This idempotency key belongs to a failed request. "
     * + "Use a new key to submit a new order.");
     * }
     */
    // Step 5: Execute the new order workflow
    return executeNewOrder(request, key, record);
  }

  private Order executeNewOrder(
      OrderRequest request,
      String key,
      IdempotencyRecord record) {

    // Step 1: Fetch product details
    ProductResponse product;

    try {

      product = productClient.getProductById(request.productId());

    } catch (RequestNotPermitted ex) {

      // RateLimiter rejected the call before reaching Product Service.
      // Keep PROCESSING so the recovery worker can retry later.

      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS,
          "Product Service rate limit exceeded. "
              + "The order workflow will be retried by recovery.",
          ex);

    } catch (RestClientResponseException ex) {

      // A product 4xx response is a definitive rejection.
      if (ex.getStatusCode().is4xxClientError()) {
        idempotencyService.markFailed(record.getId());
      }

      // A 5xx response leaves PROCESSING for later recovery.
      throw ex;
    }

    // Step 2: Persist product snapshot
    idempotencyService.saveProductSnapshot(
        record.getId(),
        product.name(),
        product.price());

    // Step 3: Persist reservation intent BEFORE the REST call
    idempotencyService.markReservationPending(record.getId());

    // Step 4: Reserve inventory using the original persisted UUID
    try {

      inventoryClient.reserveStock(
          request.productId(),
          record.getReservationId(),
          request.quantity());

    } catch (RestClientResponseException ex) {

      // A definitive 4xx rejection means reservation was not completed.
      if (ex.getStatusCode().is4xxClientError()) {
        idempotencyService.markFailed(record.getId());
      }

      // For 5xx, preserve RESERVATION_PENDING.
      // The reservation might have succeeded despite the error.
      throw ex;
    }

    // Step 5: Persist confirmed reservation
    idempotencyService.markInventoryReserved(record.getId());

    // Step 6: Calculate order amount
    BigDecimal totalPrice = product.price().multiply(
        BigDecimal.valueOf(request.quantity()));

    // Step 7: Construct order
    Order order = new Order(
        product.id(),
        product.name(),
        product.price(),
        request.quantity(),
        totalPrice,
        key);

    // Step 8: Persist a pending order before calling Payment Service.
    Order pendingOrder = idempotencyService.createPendingOrder(
        record.getId(),
        order);

    try {
      PaymentResponse createdPayment = paymentClient.createPayment(
          new PaymentRequest(
              pendingOrder.getId(),
              pendingOrder.getTotalPrice(),
              paymentCurrency),
          key + ":payment-create");

      idempotencyService.savePaymentId(
          record.getId(),
          createdPayment.id());

      PaymentResponse authorizedPayment = paymentClient.authorizePayment(
          createdPayment.id(),
          key + ":payment-authorize");

      if (!"AUTHORIZED".equals(authorizedPayment.status())) {
        return compensatePaymentFailure(request, record);
      }

      idempotencyService.markPaymentAuthorized(record.getId());

      return idempotencyService.confirmOrder(record.getId());

    } catch (RestClientResponseException ex) {

      // A payment 4xx is definitive. Cancel and release the reservation.
      if (ex.getStatusCode().is4xxClientError()) {
        return compensatePaymentFailure(request, record);
      }

      // A timeout or 5xx may mean payment succeeded. Keep PAYMENT_PENDING
      // for recovery; never release inventory blindly.
      throw ex;
    }
  }

  private Order compensatePaymentFailure(
      OrderRequest request,
      IdempotencyRecord record) {

    Order cancelledOrder = idempotencyService
        .cancelOrderForPaymentFailure(record.getId());

    inventoryClient.releaseStock(
        request.productId(),
        record.getReservationId(),
        request.quantity());

    idempotencyService.markCompensated(record.getId());

    return cancelledOrder;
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
