package com.duoc.bff_service;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/** eventos-service en memoria: un evento de 25.000 pesos, con la misma validación de capacidad y errores del real. */
class FakeEventosService {

    static final String PDF = "%PDF-prueba";

    record Compra(long id, String usuario, int cantidad) {
    }

    private final HttpServer servidor;
    private final List<Compra> compras = new CopyOnWriteArrayList<>();
    private final Map<Long, Long> tickets = new ConcurrentHashMap<>();
    private final List<String> autorizaciones = new CopyOnWriteArrayList<>();
    private volatile int capacidad;
    private volatile int estadoCompra;
    private volatile int estadoTicket;
    private volatile long demoraMs;

    FakeEventosService() {
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        servidor.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread hilo = new Thread(r);
            hilo.setDaemon(true);
            return hilo;
        }));
        servidor.createContext("/", this::atender);
        servidor.start();
        reiniciar();
    }

    void reiniciar() {
        compras.clear();
        tickets.clear();
        autorizaciones.clear();
        capacidad = 10;
        estadoCompra = 0;
        estadoTicket = 0;
        demoraMs = 0;
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    List<Compra> compras() {
        return compras;
    }

    Map<Long, Long> tickets() {
        return tickets;
    }

    List<String> autorizaciones() {
        return autorizaciones;
    }

    /** Código con que responden las compras; 0 = funcionan con normalidad. */
    void fallarCompras(int estado) {
        estadoCompra = estado;
    }

    void fallarTickets(int estado) {
        estadoTicket = estado;
    }

    /** Registra la compra, pero responde después de que el BFF dejó de esperar. */
    void demorarCompras(long ms) {
        demoraMs = ms;
    }

    private int disponibles() {
        return capacidad - compras.stream().mapToInt(Compra::cantidad).sum();
    }

    private String evento() {
        return """
                {"id":1,"nombre":"Festival","fecha":"2027-03-20T20:00:00","lugar":"Viña del Mar","precio":25000,\
                "capacidad":%d,"entradasDisponibles":%d}""".formatted(capacidad, disponibles());
    }

    private synchronized void atender(HttpExchange x) throws IOException {
        autorizaciones.add(x.getRequestHeaders().getFirst("Authorization"));
        String cuerpo = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        switch (x.getRequestMethod() + " " + x.getRequestURI().getPath()) {
            case "GET /api/eventos" -> responder(x, 200, "[" + evento() + "]");
            case "GET /api/eventos/1" -> responder(x, 200, evento());
            case "POST /api/eventos" -> {
                if (JsonPath.read(cuerpo, "$.nombre") == null) {
                    responder(x, 400, "{\"status\":400,\"mensaje\":\"Datos de entrada inválidos\","
                            + "\"detalles\":[\"nombre: El nombre es obligatorio\"]}");
                } else {
                    responder(x, 201, evento());
                }
            }
            case "POST /api/compras" -> comprar(x, cuerpo);
            case "POST /api/tickets" -> generarTicket(x, ((Number) JsonPath.read(cuerpo, "$.compraId")).longValue());
            case "GET /api/tickets/historial" -> responder(x, 200, "{\"total\":%d,\"tickets\":[%s]}".formatted(
                    tickets.size(), String.join(",", tickets.entrySet().stream().map(t -> """
                            {"id":%d,"numero":"ticket%03d","compraId":%d,"estado":"SUBIDO","rutaEfs":"/app/efs/x"}"""
                            .formatted(t.getValue(), t.getValue(), t.getKey())).toList())));
            case "GET /api/tickets/501/descargar" -> {
                x.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"ticket501.pdf\"");
                x.getResponseHeaders().add("X-Checksum-SHA256", "abc123");
                x.getResponseHeaders().add("Content-Type", "application/pdf");
                enviar(x, 200, PDF);
            }
            case "GET /api/tickets/777/descargar" -> error(x, 403,
                    "No tiene permiso para operar sobre compras o tickets de otro usuario");
            default -> error(x, 404, "No existe el recurso");
        }
    }

    private void comprar(HttpExchange x, String cuerpo) throws IOException {
        int cantidad = JsonPath.read(cuerpo, "$.cantidad");
        if (estadoCompra != 0) {
            error(x, estadoCompra, "Falla simulada");
        } else if (cantidad > disponibles()) {
            error(x, 409, "No hay entradas suficientes para 'Festival': disponibles " + disponibles()
                    + ", solicitadas " + cantidad);
        } else {
            long id = 100 + compras.size();
            compras.add(new Compra(id, JsonPath.read(cuerpo, "$.usuario"), cantidad));
            try {
                Thread.sleep(demoraMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            responder(x, 201, "{\"id\":" + id + "}");
        }
    }

    private void generarTicket(HttpExchange x, long compraId) throws IOException {
        if (estadoTicket != 0) {
            error(x, estadoTicket, "Falla simulada");
        } else if (tickets.containsKey(compraId)) {
            error(x, 409, "La compra " + compraId + " ya tiene un ticket vigente");
        } else {
            tickets.put(compraId, 400 + compraId);
            responder(x, 201, "{\"id\":" + (400 + compraId) + "}");
        }
    }

    private static void error(HttpExchange x, int estado, String mensaje) throws IOException {
        responder(x, estado, "{\"status\":%d,\"mensaje\":\"%s\"}".formatted(estado, mensaje));
    }

    private static void responder(HttpExchange x, int estado, String json) throws IOException {
        x.getResponseHeaders().add("Content-Type", "application/json");
        enviar(x, estado, json);
    }

    private static void enviar(HttpExchange x, int estado, String cuerpo) throws IOException {
        byte[] datos = cuerpo.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(estado, datos.length);
        x.getResponseBody().write(datos);
        x.close();
    }
}
