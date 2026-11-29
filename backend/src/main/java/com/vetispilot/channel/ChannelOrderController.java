package com.vetispilot.channel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/channels/{code}/orders – a channel (HTGO, GK) sends a new order.
 *
 * Channels do not log in; the HMAC signature in the headers is their proof (rule R5):
 *   X-VP-Timestamp: 1764435600                (seconds since 1970)
 *   X-VP-Signature: hex(HMAC-SHA256(key, timestamp + "." + body))
 *
 * Answers: 201 new order · 200 order was already known (no copy) · 401 signature · 404 channel/branch ·
 * 409 branch closed · 422 unknown product · 400 broken JSON.
 */
@RestController
public class ChannelOrderController {

    private final ChannelOrderService service;
    private final ObjectMapper json;
    private final Validator validator;

    public ChannelOrderController(ChannelOrderService service, ObjectMapper json, Validator validator) {
        this.service = service;
        this.json = json;
        this.validator = validator;
    }

    @PostMapping("/api/v1/channels/{code}/orders")
    public ResponseEntity<ChannelOrderService.Receipt> receive(
            @PathVariable String code,
            @RequestHeader(value = "X-VP-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-VP-Signature", required = false) String signature,
            @RequestBody String body,                       // the raw text: the signature is over exactly these bytes
            HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        String channel = service.verify(code, timestamp, signature, body, ip);

        ChannelOrderService.IncomingOrder order;
        try {
            order = json.readValue(body, ChannelOrderService.IncomingOrder.class);
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_JSON", "The order is not valid JSON.");
        }
        var problems = validator.validate(order);
        if (!problems.isEmpty()) {
            var first = problems.iterator().next();
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", first.getPropertyPath() + " " + first.getMessage());
        }

        ChannelOrderService.Receipt receipt;
        try {
            receipt = service.receive(channel, order, ip);
        } catch (DuplicateKeyException race) {
            receipt = service.existing(channel, order.orderNo());   // the same order arrived twice at the same moment
        }
        return ResponseEntity.status(receipt.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(receipt);
    }
}
