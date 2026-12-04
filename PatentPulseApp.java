package com.patentpulse;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import io.javalin.http.Context;
import io.javalin.Javalin;
import io.javalin.util.JavalinBindException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class PatentPulseApp {
    private static final Gson GSON = new Gson();
    private static final Set<String> LOCAL_ALLOWED_ORIGINS = Set.of(
            "http://localhost:3000",
            "http://127.0.0.1:3000",
            "http://localhost:5173",
            "http://127.0.0.1:5173"
    );

    private static final int DEFAULT_PORT = 7070;
    private static final int FALLBACK_PORT = 7075;

    private PatentPulseApp() {}

    public static void main(String[] args) {
        try {
            Javalin app = startServer(new AgentOrchestrator(), System.getenv("PORT"));
            Runtime.getRuntime().addShutdownHook(new Thread(app::stop));
            System.out.println("PatentPulse is running on port " + app.port());
        } catch (IllegalArgumentException | JavalinBindException exception) {
            System.err.println("Failed to start PatentPulse: " + exception.getMessage());
            System.exit(1);
        }
    }

    static Javalin startServer(AgentOrchestrator agent, String configuredPort) {
        if (configuredPort != null && !configuredPort.isBlank()) {
            int port = parsePort(configuredPort);
            return createApp(agent).start("0.0.0.0", port);
        }
        try {
            return createApp(agent).start("0.0.0.0", DEFAULT_PORT);
        } catch (JavalinBindException exception) {
            System.err.println("Port " + DEFAULT_PORT + " is already in use; starting PatentPulse on fallback port "
                    + FALLBACK_PORT + ".");
            return createApp(agent).start("0.0.0.0", FALLBACK_PORT);
        }
    }

    static Javalin createApp(AgentOrchestrator agent) {        WorkflowJobStore jobs = new WorkflowJobStore();
        Set<String> allowedOrigins = allowedOrigins();
        return Javalin.create(config -> {
                    config.staticFiles.add("/public");
                })
                .before(context -> {
                    String origin = context.header("Origin");
                    if (origin != null && !isAllowedOrigin(origin, context, allowedOrigins)) {
                        context.status(403);
                        respond(context, new ApiError("cors_origin_not_allowed",
                                "The request origin is not allowed."));
                        context.skipRemainingHandlers();
                        return;
                    }
                    if (origin != null) {
                        context.header("Access-Control-Allow-Origin", origin);
                        context.header("Vary", "Origin");
                    }
                    context.header("Access-Control-Allow-Headers", "Content-Type, Accept");
                    context.header("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
                })
                .exception(Exception.class, (exception, context) -> {
                    context.status(500);
                    respond(context, new ApiError("internal_error",
                            "An unexpected server error occurred. Please retry."));
                })
                .options("/*", context -> context.status(204))
                .get("/api/health", context -> {
                    JinaStatus jinaStatus = agent.checkJinaAvailability();
                    List<ProviderStatus> aiStatuses = agent.checkAiProvidersAvailability();
                    ProviderStatus groqStatus = aiStatuses.stream()
                            .filter(status -> status.provider().equals("Groq"))
                            .findFirst()
                            .orElse(new ProviderStatus("Groq", false, false,
                                    "Groq provider is not configured."));
                    ProviderStatus geminiStatus = aiStatuses.stream()
                            .filter(status -> status.provider().equals("Gemini"))
                            .findFirst()
                            .orElse(new ProviderStatus("Gemini", false, false,
                                    "Gemini provider is not configured."));
                    ProviderStatus webStatus = agent.checkWebRetrievalAvailability();
                    String activeProvider = groqStatus.available() ? "Groq AI"
                            : geminiStatus.available() ? "Gemini AI" : "PatentPulse deterministic fallback";
                    respond(context, new HealthResponse("ok",
                            activeProvider,
                            jinaStatus.configured(), jinaStatus.available(), jinaStatus.message(),
                            webStatus.configured(), webStatus.available(), webStatus.message(),
                            groqStatus.configured(), groqStatus.available(), groqStatus.message(),
                            geminiStatus.configured(), geminiStatus.primaryKeyConfigured(),
                            geminiStatus.secondaryKeyConfigured(), geminiStatus.available(),
                            geminiStatus.message()));
                })
                .post("/api/research/jobs", context -> {
                    ResearchRequest request = parseResearchRequest(context);
                    if (request == null) {
                        return;
                    }
                    try {
                        ResearchJobAccepted accepted = jobs.start(request.idea(), agent);
                        context.status(202);
                        respond(context, accepted);
                    } catch (IllegalArgumentException exception) {
                        context.status(400);
                        respond(context, new ApiError("invalid_idea", exception.getMessage()));
                    } catch (WorkflowCapacityException exception) {
                        context.status(503);
                        respond(context, new ApiError("workflow_capacity", exception.getMessage()));
                    }
                })
                .get("/api/research/jobs/{jobId}", context -> {
                    ResearchJobSnapshot snapshot = jobs.get(context.pathParam("jobId"));
                    if (snapshot == null) {
                        context.status(404);
                        respond(context, new ApiError("workflow_not_found", "Research workflow was not found."));
                        return;
                    }
                    respond(context, snapshot);
                })
                .post("/api/research", context -> {
                    ResearchRequest request = parseResearchRequest(context);
                    if (request == null) {
                        return;
                    }
                    try {
                        respond(context, agent.research(request.idea()));
                    } catch (IllegalArgumentException exception) {
                        context.status(400);
                        respond(context, new ApiError("invalid_idea", exception.getMessage()));
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        context.status(503);
                        respond(context, new ApiError("interrupted", "Research was interrupted. Please retry."));
                    } catch (java.io.IOException exception) {
                        context.status(502);
                        respond(context, new ApiError("research_provider_error", exception.getMessage()));
                    }
                });
    }

    private static int parsePort(String configuredPort) {
        try {
            int port = Integer.parseInt(configuredPort.trim());
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("PORT must be between 1 and 65535.");
            }
            return port;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("PORT must be a whole number.", exception);
        }
    }

    private static boolean isAllowedOrigin(String origin, Context context, Set<String> allowedOrigins) {
        String normalizedOrigin = origin.replaceAll("/+$", "");
        if (allowedOrigins.contains(normalizedOrigin)) {
            return true;
        }
        String host = context.host();
        if (host == null || host.isBlank()) {
            return false;
        }
        return normalizedOrigin.equalsIgnoreCase("http://" + host)
                || normalizedOrigin.equalsIgnoreCase("https://" + host);
    }

    private static Set<String> allowedOrigins() {
        Set<String> origins = new LinkedHashSet<>(LOCAL_ALLOWED_ORIGINS);
        String configured = System.getenv("CORS_ALLOWED_ORIGINS");
        if (configured != null) {
            origins.addAll(Arrays.stream(configured.split(","))
                    .map(String::trim)
                    .filter(origin -> !origin.isEmpty())
                    .map(origin -> origin.replaceAll("/+$", ""))
                    .collect(Collectors.toSet()));
        }
        return origins;
    }

    private static void respond(Context context, Object body) {
        context.contentType("application/json").result(GSON.toJson(body));
    }

    private static ResearchRequest parseResearchRequest(Context context) {
        try {
            ResearchRequest request = GSON.fromJson(context.body(), ResearchRequest.class);
            if (request == null) {
                context.status(400);
                respond(context, new ApiError("invalid_request", "Request body must be a JSON object."));
                return null;
            }
            return request;
        } catch (JsonParseException exception) {
            context.status(400);
            respond(context, new ApiError("invalid_json", "Request body must be valid JSON."));
            return null;
        }
    }

    private record HealthResponse(
            String status,
            String activeProvider,
            boolean jinaConfigured,
            boolean jinaAvailable,
            String message,
            boolean webConfigured,
            boolean webAvailable,
            String webMessage,
            boolean groqConfigured,
            boolean groqAvailable,
            String groqMessage,
            boolean geminiConfigured,
            boolean geminiPrimaryKeyConfigured,
            boolean geminiSecondaryKeyConfigured,
            boolean geminiAvailable,
            String geminiMessage
    ) {}
}
