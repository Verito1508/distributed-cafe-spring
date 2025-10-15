package com.example.gateway_service.api;

import com.example.gateway_service.config.AppProps;
import com.example.gateway_service.core.RoundRobin;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class OrderProxyController {
  private final WebClient http;
  private final RoundRobin rr;
  private final Duration timeout;

  public OrderProxyController(WebClient http, AppProps props) {
    this.http = http;
    this.rr = new RoundRobin(props.backends());
    this.timeout = Duration.ofMillis(props.requestTimeoutMillis());
  }

  // Proxy de creación de pedidos: POST /api/orders
  @PostMapping("/orders")
  public Mono<ResponseEntity<String>> createOrder(@RequestBody String body) {
    String target = rr.next();
    String url = target + "/api/orders";
    return http.post().uri(url)
        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .bodyValue(body)
        .exchangeToMono(resp -> resp.toEntity(String.class))
        .timeout(timeout)
        .onErrorResume(e -> Mono.just(ResponseEntity
            .status(HttpStatus.BAD_GATEWAY)
            .body("{\"error\":\"gateway_failed\",\"detail\":\"" + e.getMessage() + "\"}")));
  }

  // Estado agregado: GET /api/status  (consulta status de cada backend)
  @GetMapping("/status")
  public Mono<ResponseEntity<Object>> status() {
    return Mono.zip(
      http.get().uri(rr.all().get(0)+"/api/status").retrieve().bodyToMono(Map.class)
          .onErrorReturn(Map.of("error","down")),
      http.get().uri(rr.all().get(1)+"/api/status").retrieve().bodyToMono(Map.class)
          .onErrorReturn(Map.of("error","down"))
    ).map(t -> ResponseEntity.ok(Map.of(
        "backends", rr.all(),
        "s1", t.getT1(),
        "s2", t.getT2()
    )));
  }
}
