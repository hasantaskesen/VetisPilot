package com.vetispilot.channel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/channels/{code}/status – the channel reports what happened to an order (US-11, US-12):
 *   {"orderNo":"HT-10510","part":2,"status":"ON_THE_WAY","courierName":"Ali D."}
 *   {"orderNo":"HT-10510","status":"DELIVERED","part":2}
 *   {"orderNo":"HT-10530","status":"CANCELLED","reason":"CUSTOMER_CANCELLED"}
 * Signed exactly like a new order (headers X-VP-Timestamp and X-VP-Signature, rule R5).
 */
@RestController
public class ChannelStatusController {

    private final ChannelOrderService orders;          // only for the signature check
    private final ChannelStatusService status;
    private final ObjectMapper json;
    private final Validator validator;

    public ChannelStatusController(ChannelOrderService orders, ChannelStatusService status, ObjectMapper json, Validator validator) {
        this.orders = orders;
        this.status = status;
        this.json = json;
        this.validator = validator;
    }

    @PostMapping("/api/v1/channels/{code}/status")
    public ChannelStatusService.StatusReceipt report(
            @PathVariable String code,
            @RequestHeader(value = "X-VP-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-VP-Signature", required = false) String signature,
            @RequestBody String body,
            HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        String channel = orders.verify(code, timestamp, signature, body, ip);
        ChannelStatusService.StatusMessage msg;
        try {
            msg = json.readValue(body, ChannelStatusService.StatusMessage.class);
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_JSON", "The message is not valid JSON.");
        }
        var problems = validator.validate(msg);
        if (!problems.isEmpty()) {
            var first = problems.iterator().next();
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", first.getPropertyPath() + " " + first.getMessage());
        }
        return status.apply(channel, msg, ip);
    }
}
