# PatentPulse

PatentPulse is a Java 25/Javalin innovation research workspace with a static HTML/CSS/JavaScript frontend. Groq is the preferred AI provider and Gemini remains its creative and fallback provider for structured interpretation and final synthesis. Web retrieval runs through a failover chain (Tavily primary, Jina fallback); OpenAlex, Crossref, and Google Patents provide evidence retrieval. The workflow now includes a Divergent Innovation Engine, an Innovation Critic, Novelty Screening, and a concept-driven Blueprint Composer alongside the six analysis modules, all of which explicitly distinguish retrieved facts, AI interpretation, hypotheses, estimates, and recommendations.

## Requirements

- Java 25+
- Maven 3.9+
- A Groq API key and/or Gemini API key for generative analysis
- A Tavily API key for primary web retrieval (Jina remains an optional fallback)

## Configure and run

Set provider credentials in process environment variables or the ignored root `.env` file. Groq is preferred; Gemini is used as a per-request fallback when it is configured:

```dotenv
GROQ_API_KEY=your_groq_api_key
GROQ_MODEL=llama-3.3-70b-versatile
GEMINI_API_KEY=your_gemini_api_key
GEMINI_API_KEY_2=your_secondary_gemini_api_key
JINA_API_KEY=your_optional_jina_api_key
TAVILY_API_KEY=your_tavily_api_key
TAVILY_API_KEY_2=your_secondary_tavily_api_key
```

This project uses plain Java/Javalin rather than Spring and does not include `application.properties`. Groq configuration accepts the Java system property `-Dgroq.api.key=...`, the `GROQ_API_KEY` environment variable, or `GROQ_API_KEY`/`groq.api.key` in the root `.env`; an environment placeholder such as `groq.api.key=${GROQ_API_KEY}` is also supported. Process environment variables override dotenv values. `GROQ_MODEL` defaults to `llama-3.3-70b-versatile`, a Groq production model; set it to a model available to your account if needed.

Check `mvn -version` before building or starting the backend and confirm it reports Java 25. The `exec:java` goal runs inside Maven's JVM, so Maven must be launched with JDK 25.

The root `.env` file is ignored by Git. Never put provider keys in frontend assets, browser responses, source code, or Git. Groq uses the OpenAI-compatible Chat Completions endpoint with bearer authentication and JSON-mode output. HTTP errors, timeouts, rate limits, and malformed responses are reported without exposing credentials. Gemini remains available as fallback and uses its bounded secondary-key retry behavior. `GEMINI_MODEL` defaults to `gemini-3.5-flash-lite`; `GEMINI_API_ENDPOINT` and `RESEARCH_MAX_ITERATIONS` are optional overrides.

`GET /api/health` performs a minimal authenticated completion check for each configured AI provider. It reports configuration and live availability separately and never returns key values.

PowerShell, from the project root:

```powershell
mvn test
mvn exec:java
```

Open `http://localhost:7070`. `PORT` may optionally change the server port. If an AI provider is unavailable or a key is missing or rejected, the workflow tries the other configured AI provider and then preserves the source-backed deterministic analysis; it never creates substitute evidence. Web retrieval failure leaves OpenAlex, Crossref, and Google Patents available.

## Deployment configuration

Render build command:

```text
mvn clean package
```

Render start command:

```text
mvn -q exec:java
```

Set `PORT` automatically provided by Render. Set `CORS_ALLOWED_ORIGINS` to the exact Vercel frontend origin(s), comma-separated. Set `GROQ_API_KEY` and/or `GEMINI_API_KEY`, and optionally `JINA_API_KEY`, `TAVILY_API_KEY`, `TAVILY_API_KEY_2`, `GROQ_MODEL`, `GEMINI_MODEL`, `GEMINI_API_ENDPOINT`, and `RESEARCH_MAX_ITERATIONS` in the Render environment.

Vercel build command:

```text
node scripts/build-vercel.mjs
```

Vercel output directory:

```text
dist
```

Set the Vercel environment variable `RENDER_BACKEND_URL` to the exact public Render backend origin, for example `https://your-service.onrender.com`. Do not include a path or trailing slash.

## Web retrieval, capability, and API status

PatentPulse uses Tavily's Search API as the primary web retrieval source (`https://api.tavily.com/search`) with Jina Search as a fallback, sends backend-only bearer authorization headers, and requests JSON results. Groq and Gemini are called only from the Java backend; AI interpretation does not create source records.

`GET /api/health` reports web retrieval (Tavily/Jina), Groq, and Gemini configuration and live availability without revealing keys. It includes `webConfigured`, `webAvailable`, `webMessage`, `jinaConfigured`, `jinaAvailable`, `groqConfigured`, `groqAvailable`, `groqMessage`, `geminiConfigured`, `geminiAvailable`, `geminiMessage`, and the `activeProvider`.

## Research workflow and endpoints

The workflow stages are PLAN, ACT, OBSERVE, REASON, REPEAT, DIVERGENT, BLUEPRINT, and SYNTHESIZE. The Divergent Innovation Engine generates multiple candidate concepts with the creative provider, screens novelty against retrieved evidence, runs the Innovation Critic, and refines accepted candidates before concept-driven blueprint composition. Idea framing, bounded research reflection, critique, and final report synthesis use Groq first and Gemini as a per-operation fallback, with transparent deterministic fallbacks when neither provider can complete a request. Comparisons preserve source-backed evidence and AI-generated interpretations remain separate from sourced facts. Gaps are low-confidence research hypotheses only when source records exist. Feasibility ratings and roadmap content are qualitative recommendations, not experimental results. Reports distinguish retrieved facts, AI interpretation, hypotheses, estimates, and recommendations; cited links point to retrieved records.

- `POST /api/research` accepts `{"idea":"..."}` and returns a report.
- `POST /api/research/jobs` returns `202` and a `jobId`.
- `GET /api/research/jobs/{jobId}` returns actual workflow events, tool/query counts, status, and the final report or error.
- `RESEARCH_MAX_ITERATIONS` bounds retrieval from 1 to 5 (default `3`).

Search-source errors are included as warnings and preserve evidence from other successful sources. Empty results do not imply that prior art does not exist. This is research discovery, not legal advice or a patentability opinion.

## Layout

- `src/main/java/com/patentpulse/` — Javalin API, divergent engine, innovation critic, novelty screening, orchestration, retrieval tools, and source clients
- `src/main/resources/public/` — static frontend
- `src/test/java/com/patentpulse/` — module, orchestration, source, and mock HTTP tests
