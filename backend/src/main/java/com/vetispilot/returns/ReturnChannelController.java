package com.vetispilot.returns;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vetispilot.channel.ChannelOrderRepository;
import com.vetispilot.channel.ChannelOrderService;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The parts of returns that come from outside, without a branch login:
 * POST /api/v1/channels/{code}/returns        – signed return request of a customer (US-18)
 * POST /api/v1/channels/{code}/return-status  – signed courier update: ON_WAY, AT_STORE
 * POST /api/v1/handover/preview  {"token":…}  – the courier sees what he is handing over
 * POST /api/v1/handover/confirm  {"token":…}  – the courier scanned the QR code: received, refund (US-48, US-49)
 */
@RestController
public class ReturnChannelController {

    private final ReturnService returns;
    private final ChannelOrderService signatures;
    private final ChannelOrderRepository channels;
    private final ObjectMapper json;
    private final Validator validator;

    public ReturnChannelController(ReturnService returns, ChannelOrderService signatures, ChannelOrderRepository channels,
                                   ObjectMapper json, Validator validator) {
        this.returns = returns;
        this.signatures = signatures;
        this.channels = channels;
        this.json = json;
        this.validator = validator;
    }

    @PostMapping("/api/v1/channels/{code}/returns")
    public ResponseEntity<ReturnService.ChannelReceipt> request(@PathVariable String code,
            @RequestHeader(value = "X-VP-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-VP-Signature", required = false) String signature,
            @RequestBody String body, HttpServletRequest req) {
        String channel = signatures.verify(code, timestamp, signature, body, req.getRemoteAddr());
        var in = read(body, ReturnService.ChannelRequest.class);
        var receipt = returns.request(channelId(channel), channel, in, req.getRemoteAddr());
        return ResponseEntity.status(receipt.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(receipt);
    }

    @PostMapping("/api/v1/channels/{code}/return-status")
    public ReturnService.CourierReceipt courier(@PathVariable String code,
            @RequestHeader(value = "X-VP-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-VP-Signature", required = false) String signature,
            @RequestBody String body, HttpServletRequest req) {
        String channel = signatures.verify(code, timestamp, signature, body, req.getRemoteAddr());
        return returns.courierUpdate(channelId(channel), read(body, ReturnService.CourierUpdate.class), req.getRemoteAddr());
    }

    @PostMapping("/api/v1/handover/confirm")
    public ReturnService.CourierView confirm(@RequestBody ReturnService.Token body, HttpServletRequest req) {
        if (body.token() == null || body.token().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "No code.");
        }
        return returns.confirmByCourier(body.token(), req.getRemoteAddr());
    }

    @PostMapping("/api/v1/handover/preview")
    public ReturnService.CourierView preview(@RequestBody ReturnService.Token body) {
        if (body.token() == null || body.token().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "No code.");
        }
        return returns.previewForCourier(body.token());
    }

    private short channelId(String code) {
        return channels.channelId(code).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", code));
    }

    private <T> T read(String body, Class<T> type) {
        T value;
        try {
            value = json.readValue(body, type);
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_JSON", "The message is not valid JSON.");
        }
        var problems = validator.validate(value);
        if (!problems.isEmpty()) {
            var first = problems.iterator().next();
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", first.getPropertyPath() + " " + first.getMessage());
        }
        return value;
    }
}
