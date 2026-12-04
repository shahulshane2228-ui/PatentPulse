const state = {
  recentJobs: [],
  activeJobId: null,
  activeIdea: "",
  report: null,
  loggedIn: false
};

const API_BASE_URL = (() => {
  const configured = window.PATENTPULSE_CONFIG?.apiBaseUrl?.trim();
  if (configured) return configured.replace(/\/+$/, "");
  if (["localhost", "127.0.0.1"].includes(window.location.hostname)
      && ["3000", "5173"].includes(window.location.port)) {
    return "http://localhost:7070";
  }
  return "";
})();

function apiUrl(path) {
  return `${API_BASE_URL}${path}`;
}

const form = document.querySelector("#idea-form");
const ideaInput = document.querySelector("#idea");
const charCount = document.querySelector("#char-count");
const submitButton = document.querySelector("#submit-button");
const healthRefresh = document.querySelector("#health-refresh");
const activityPanel = document.querySelector("#activity-panel");
const timeline = document.querySelector("#agent-timeline");
const requestError = document.querySelector("#request-error");
const jobError = document.querySelector("#job-error");
const retryButton = document.querySelector("#retry-polling");
const reportElement = document.querySelector("#report");

const moduleLabels = {
  PLAN: "Workflow planning",
  IDEA_DNA: "Idea DNA Analyzer",
  ACT: "Web retrieval · Prior-Art Intelligence",
  OBSERVE: "Prior-Art Intelligence · observation",
  REASON: "Prior-Art Intelligence · evidence review",
  REPEAT: "Search decision",
  PRIOR_ART: "Prior-Art Intelligence",
  INNOVATION_GAP: "Innovation Gap Mapper",
  REALITY_CHECK: "Reality Check Engine",
  RESOURCEBRIDGE: "ResourceBridge",
  DIVERGENT: "Divergent Innovation Engine",
  BLUEPRINT: "Concept-driven Innovation Blueprint",
  SYNTHESIZE: "Report synthesis"
};

const reportNavigation = [
  ["executive-summary", "Executive summary"],
  ["problem-definition", "Problem definition"],
  ["idea-dna", "Idea DNA"],
  ["existing-solutions", "Existing solutions"],
  ["prior-art", "Prior art"],
  ["innovation-gaps", "Gap hypotheses"],
  ["reality-check", "Reality check"],
  ["resource-bridge", "Resources"],
  ["innovation-engine", "Innovation engine"],
  ["system-architecture", "System architecture"],
  ["blueprint", "Blueprint"],
  ["unique-features", "Unique features"],
  ["evidence-notes", "Reliability"],
  ["execution-trace", "Execution trace"]
];

ideaInput.addEventListener("input", updateCharacterCount);
form.addEventListener("submit", startResearch);
healthRefresh.addEventListener("click", checkHealth);
retryButton.addEventListener("click", resumeActiveJob);

for (const button of document.querySelectorAll("[data-example]")) {
  button.addEventListener("click", () => {
    ideaInput.value = button.dataset.example;
    updateCharacterCount();
    ideaInput.focus();
  });
}

function hideRequestError() {
  requestError.textContent = "";
  requestError.classList.add("hidden");
}

function handleJobWatchError(error) {
  if (error instanceof WorkflowFailedError) {
    hideRequestError();
    retryButton.classList.add("hidden");
    return;
  }
  showRequestError(error.message || "Could not reconnect to this research job.");
  retryButton.classList.remove("hidden");
}

for (const button of document.querySelectorAll("[data-auth-open]")) {
  button.addEventListener("click", () => openAuthDialog(button.dataset.authOpen));
}

document.querySelector("#auth-close").addEventListener("click", closeAuthDialog);
document.querySelector("#login-tab").addEventListener("click", () => setAuthTab("login"));
document.querySelector("#signup-tab").addEventListener("click", () => setAuthTab("signup"));
document.querySelector("#login-form").addEventListener("submit", handleAuthPreview);
document.querySelector("#signup-form").addEventListener("submit", handleAuthPreview);
document.querySelector("#auth-dialog").addEventListener("close", resetAuthDialog);
document.querySelector("#header-logout").addEventListener("click", logout);

updateCharacterCount();
renderRecentJobs();
showLanding();

function updateCharacterCount() {
  charCount.textContent = `${ideaInput.value.length.toLocaleString()} / 2,000`;
}

async function checkHealth() {
  const indicator = document.querySelector("#health-indicator");
  const title = document.querySelector("#health-title");
  const message = document.querySelector("#health-message");
  healthRefresh.disabled = true;
  indicator.className = "health-indicator health-unknown";
  title.textContent = "Checking research providers…";
  message.textContent = "Reading current backend health.";

  try {
    const response = await fetch(apiUrl("/api/health"), { headers: { Accept: "application/json" }, cache: "no-store" });
    const health = await readJson(response);
    if (!response.ok) {
      throw new Error(health.error || `Health check failed (${response.status}).`);
    }
    const jinaStatus = health.jinaAvailable
      ? health.message || "Jina Search is reachable."
      : health.jinaConfigured
        ? health.message || "Jina Search is unavailable."
        : "Jina Search is not configured.";
    const webStatus = health.webAvailable
      ? (health.webMessage || "Web retrieval is reachable.")
      : health.webConfigured
        ? (health.webMessage || "Web retrieval is unavailable.")
        : "Web retrieval is not configured.";
    const retrievalSummary = `${webStatus} ${jinaStatus}`;
    if (health.groqAvailable && health.geminiAvailable) {
      indicator.className = "health-indicator health-ready";
      title.textContent = "Groq & Gemini connected";
      message.textContent = `${health.activeProvider} is preferred. ${health.groqMessage} ${health.geminiMessage} ${retrievalSummary}`;
    } else if (health.groqAvailable) {
      indicator.className = "health-indicator health-ready";
      title.textContent = "Groq connected";
      message.textContent = `${health.groqMessage} Gemini ${health.geminiConfigured ? "is unavailable: " + health.geminiMessage : "is not configured."} ${retrievalSummary}`;
    } else if (health.geminiAvailable) {
      indicator.className = "health-indicator health-ready";
      title.textContent = "Gemini fallback connected";
      message.textContent = `Groq is unavailable: ${health.groqConfigured ? health.groqMessage : "not configured."} ${health.geminiMessage} ${retrievalSummary}`;
    } else if (health.groqConfigured || health.geminiConfigured) {
      indicator.className = "health-indicator health-down";
      title.textContent = "AI providers unavailable";
      message.textContent = `Groq: ${health.groqConfigured ? health.groqMessage : "not configured."} Gemini: ${health.geminiConfigured ? health.geminiMessage : "not configured."} Source-backed deterministic analysis remains available. ${retrievalSummary}`;
    } else if (health.webAvailable) {
      indicator.className = "health-indicator health-warning";
      title.textContent = "AI provider setup needed";
      message.textContent = "Configure GROQ_API_KEY (or groq.api.key) and/or GEMINI_API_KEY for AI analysis. Web retrieval is reachable.";
    } else if (!health.webConfigured) {
      indicator.className = "health-indicator health-warning";
      title.textContent = "Provider setup needed";
      message.textContent = "Configure GROQ_API_KEY (or groq.api.key) and/or GEMINI_API_KEY for AI analysis, plus a web retrieval key for research sources. OpenAlex, Crossref and Google Patents remain usable.";
    } else {
      indicator.className = "health-indicator health-down";
      title.textContent = "Web retrieval unavailable";
      message.textContent = `${retrievalSummary} Configure GROQ_API_KEY (or groq.api.key) and/or GEMINI_API_KEY for AI analysis.`;
    }
  } catch (error) {
    indicator.className = "health-indicator health-down";
    title.textContent = "Backend health unknown";
    message.textContent = error.message || "Could not read the health endpoint.";
  } finally {
    healthRefresh.disabled = false;
  }
}

async function startResearch(event) {
  event.preventDefault();
  if (!form.reportValidity()) return;

  clearRequestError();
  hideJobError();
  hideReport();
  state.activeIdea = ideaInput.value.trim();
  state.activeJobId = null;
  setSubmitting(true);
  showActivity();
  setJobStatus("Submitting", "pending");
  setCurrentStage("Submitting the research request", "Waiting for the backend to accept the job.", "—", "No tool call reported yet");
  timeline.replaceChildren();
  updateTimelineCount(0);

  try {
    const response = await fetch(apiUrl("/api/research/jobs"), {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({ idea: state.activeIdea })
    });
    const accepted = await readJson(response);
    if (!response.ok) {
      throw new Error(accepted.error || `Research request failed (${response.status}).`);
    }
    if (!accepted.jobId) {
      throw new Error("The backend accepted the request without returning a job ID.");
    }

    state.activeJobId = accepted.jobId;
    addRecentJob(accepted.jobId, state.activeIdea);
    await watchJob(accepted.jobId);
  } catch (error) {
    if (error instanceof WorkflowFailedError) {
      hideRequestError();
      retryButton.classList.add("hidden");
    } else {
      showRequestError(error.message || "Could not start research. Check the backend connection and try again.");
    }
    setJobStatus("Failed", "failed");
  } finally {
    setSubmitting(false);
  }
}

async function watchJob(jobId) {
  let transientFailures = 0;
  retryButton.classList.add("hidden");
  hideJobError();
  showActivity();

  while (true) {
    let response;
    try {
      response = await fetch(apiUrl(`/api/research/jobs/${encodeURIComponent(jobId)}`), {
        headers: { Accept: "application/json" },
        cache: "no-store"
      });
    } catch (error) {
      transientFailures += 1;
      if (transientFailures >= 4) {
        throw new Error(`Lost connection while checking job ${jobId}. The backend job may still be running.`);
      }
      showConnectionNotice("Connection interrupted. Retrying the real job-status request…");
      await delay(Math.min(600 * transientFailures, 1800));
      continue;
    }

    const snapshot = await readJson(response);
    if (response.status === 503 || response.status === 502 || response.status === 429) {
      transientFailures += 1;
      if (transientFailures >= 4) {
        throw new Error(snapshot.error || `Status polling returned HTTP ${response.status}.`);
      }
      showConnectionNotice(snapshot.error || `Status service returned HTTP ${response.status}; retrying.`);
      await delay(Math.min(600 * transientFailures, 1800));
      continue;
    }
    if (!response.ok) {
      throw new Error(snapshot.error || `Could not read job status (${response.status}).`);
    }
    transientFailures = 0;
    hideJobError();
    updateJobView(snapshot);

    if (snapshot.status === "failed") {
      throw new WorkflowFailedError(snapshot.error || "The backend reported that the research job failed.");
    }
    if (snapshot.status === "completed") {
      if (!snapshot.report) {
        throw new Error("The backend marked this job complete without returning a report.");
      }
      state.report = snapshot.report;
      updateRecentJob(jobId, "completed");
      renderReport(snapshot.report, jobId);
      return;
    }
    if (!["accepted", "running"].includes(snapshot.status)) {
      throw new Error(`The backend returned an unknown job state: ${snapshot.status || "empty"}.`);
    }
    await delay(650);
  }
}

function updateJobView(snapshot) {
  const events = Array.isArray(snapshot.events) ? snapshot.events : [];
  renderTimeline(events);
  const latest = events[events.length - 1];
  const iteration = latest?.iteration || 0;
  document.querySelector("#job-iteration").textContent = iteration
    ? `Iteration ${iteration}` : "Planning";
  setJobStatus(snapshot.status, snapshot.status);

  if (!latest) {
    setCurrentStage(
      snapshot.currentStage || "Waiting for backend events",
      "The job exists; the agent has not emitted an event yet.",
      "—",
      "No tool call reported yet"
    );
  } else {
    const module = moduleLabels[latest.stage] || latest.stage.replaceAll("_", " ");
    const toolEvent = [...events].reverse().find(item => item.tool);
    const tool = toolEvent?.tool || "—";
    const query = toolEvent?.query || "No tool call reported yet";
    const observation = [latest.observation, latest.repeatReason && `Decision: ${latest.repeatReason}`]
      .filter(Boolean).join(" ");
    setCurrentStage(module, observation, tool, query);
  }

  if (snapshot.status === "failed" && snapshot.error) {
    showJobError(snapshot.error);
  }
  updateRecentJob(snapshot.jobId, snapshot.status);
}

function renderTimeline(events) {
  timeline.replaceChildren();
  for (const event of events) {
    const item = document.createElement("li");
    item.className = "timeline-event";

    const marker = document.createElement("span");
    marker.className = `timeline-marker ${event.status === "failed" ? "failed" : event.status === "completed" ? "completed" : ""}`;
    marker.setAttribute("aria-hidden", "true");

    const content = document.createElement("div");
    content.className = "timeline-content";
    const title = document.createElement("div");
    title.className = "timeline-title";
    const stage = document.createElement("span");
    stage.className = "timeline-stage";
    stage.textContent = moduleLabels[event.stage] || event.stage;
    const action = document.createElement("span");
    action.textContent = formatAction(event.action);
    const status = document.createElement("span");
    status.className = "timeline-status";
    status.textContent = event.status || "recorded";
    title.append(stage, action, status);

    const observation = document.createElement("p");
    observation.className = "timeline-observation";
    observation.textContent = event.observation || "Backend event recorded.";
    content.append(title, observation);

    const meta = [];
    if (event.tool) meta.push(`Tool: ${event.tool}`);
    if (event.query) meta.push(`Query: ${event.query}`);
    meta.push(`${Number(event.resultsReceived) || 0} result(s)`);
    if (event.repeatReason) meta.push(`Repeat reason: ${event.repeatReason}`);
    if (meta.length) {
      const metaLine = document.createElement("div");
      metaLine.className = "timeline-meta";
      metaLine.textContent = meta.join(" · ");
      content.append(metaLine);
    }

    const time = document.createElement("time");
    time.className = "timeline-time";
    time.textContent = formatTimestamp(event.timestamp);
    if (event.timestamp) time.dateTime = event.timestamp;

    item.append(marker, content, time);
    timeline.append(item);
  }
  updateTimelineCount(events.length);
}

function setCurrentStage(stage, observation, tool, query) {
  document.querySelector("#current-stage").textContent = stage;
  document.querySelector("#current-observation").textContent = observation || "Backend event received.";
  document.querySelector("#current-tool").textContent = tool;
  document.querySelector("#current-query").textContent = query;
}

function setJobStatus(label, status) {
  const pill = document.querySelector("#job-state-indicator");
  const normalized = ["accepted", "running", "completed", "failed"].includes(status) ? status : "pending";
  pill.className = `state-pill state-${normalized}`;
  pill.textContent = label;
}

function updateTimelineCount(count) {
  document.querySelector("#timeline-count").textContent = `${count} event${count === 1 ? "" : "s"}`;
}

function showActivity() {
  activityPanel.classList.remove("hidden");
}

function showRequestError(message) {
  requestError.textContent = message;
  requestError.classList.remove("hidden");
  if (state.activeJobId) retryButton.classList.remove("hidden");
}

function clearRequestError() {
  requestError.textContent = "";
  requestError.classList.add("hidden");
}

function showJobError(message) {
  jobError.textContent = message;
  jobError.classList.remove("hidden");
}

function hideJobError() {
  jobError.textContent = "";
  jobError.classList.add("hidden");
}

function showConnectionNotice(message) {
  jobError.textContent = message;
  jobError.classList.remove("hidden");
}

function setSubmitting(isSubmitting) {
  submitButton.disabled = isSubmitting;
  submitButton.querySelector("[data-submit-label]").textContent = isSubmitting ? "Researching…" : "Start research";
  submitButton.setAttribute("aria-busy", String(isSubmitting));
}

function addRecentJob(jobId, idea) {
  state.recentJobs = state.recentJobs.filter(job => job.id !== jobId);
  state.recentJobs.unshift({ id: jobId, idea, status: "accepted" });
  state.recentJobs = state.recentJobs.slice(0, 5);
  renderRecentJobs();
}

function updateRecentJob(jobId, status) {
  const job = state.recentJobs.find(item => item.id === jobId);
  if (job) {
    job.status = status;
    renderRecentJobs();
  }
}

function renderRecentJobs() {
  const list = document.querySelector("#history-list");
  const empty = document.querySelector("#history-empty");
  const count = document.querySelector("#job-count");
  list.replaceChildren();
  count.textContent = String(state.recentJobs.length);
  empty.classList.toggle("hidden", state.recentJobs.length > 0);

  for (const job of state.recentJobs) {
    const item = document.createElement("li");
    const button = document.createElement("button");
    button.type = "button";
    button.className = "history-item history-item-button";
    button.dataset.jobId = job.id;
    button.setAttribute("aria-label", `View research job ${job.status}: ${job.idea}`);

    const status = document.createElement("span");
    status.className = `history-status ${job.status}`;
    status.setAttribute("aria-hidden", "true");
    const copy = document.createElement("span");
    copy.className = "history-copy";
    const title = document.createElement("strong");
    title.textContent = job.idea;
    const detail = document.createElement("span");
    detail.textContent = `${job.status} · ${job.id.slice(0, 8)}`;
    copy.append(title, detail);
    button.append(status, copy);
    button.addEventListener("click", () => loadRecentJob(job.id));
    item.append(button);
    list.append(item);
  }
}

async function loadRecentJob(jobId) {
  const job = state.recentJobs.find(item => item.id === jobId);
  if (!job) return;
  state.activeJobId = jobId;
  state.activeIdea = job.idea;
  clearRequestError();
  hideJobError();
  hideReport();
  timeline.replaceChildren();
  setSubmitting(true);
  showActivity();
  try {
    await watchJob(jobId);
  } catch (error) {
    handleJobWatchError(error);
  } finally {
    setSubmitting(false);
  }
}

async function resumeActiveJob() {
  if (!state.activeJobId) return;
  clearRequestError();
  setSubmitting(true);
  try {
    await watchJob(state.activeJobId);
  } catch (error) {
    handleJobWatchError(error);
  } finally {
    setSubmitting(false);
  }
}

function renderReport(report, jobId) {
  if (!report || !report.ideaDna) {
    throw new Error("The completed research job returned an incomplete report.");
  }
  reportElement.replaceChildren();
  reportElement.dataset.jobId = jobId;

  const topbar = document.createElement("div");
  topbar.className = "report-topbar";
  const reportLabel = document.createElement("span");
  reportLabel.className = "report-label";
  reportLabel.textContent = "RESEARCH REPORT · COMPLETE";
  const actions = document.createElement("div");
  actions.className = "report-actions";
  const printButton = createButton("Print report", "button button-secondary", () => window.print());
  const exportButton = createButton("Export JSON", "button button-secondary", () => exportReport(report, jobId));
  actions.append(printButton, exportButton);
  topbar.append(reportLabel, actions);

  const header = document.createElement("header");
  header.className = "report-heading";
  header.id = "report-title";
  header.tabIndex = -1;
  const title = document.createElement("h2");
  title.textContent = "Innovation research brief";
  const summary = document.createElement("p");
  summary.className = "report-summary";
  summary.textContent = report.ideaDna.summary || "No executive summary was returned.";
  header.append(title, summary);

  const metrics = document.createElement("div");
  metrics.className = "report-metrics";
  metrics.append(
    metricChip("Retrieved records", report.priorArt?.length ?? 0),
    metricChip("Search iterations", report.researchIterations ?? 0),
    metricChip("Tool executions", report.toolExecutions?.length ?? 0),
    metricChip("Analysis", report.analysisMode || "Deterministic heuristics")
  );

  const nav = document.createElement("nav");
  nav.className = "report-nav";
  nav.setAttribute("aria-label", "Report sections");
  for (const [id, label] of reportNavigation) {
    const link = document.createElement("a");
    link.href = `#${id}`;
    link.textContent = label;
    nav.append(link);
  }

  const modules = document.createElement("div");
  modules.className = "report-modules";
  const evidenceByReference = new Map((report.priorArt || []).map(item => [evidenceReference(item), item]));
  modules.append(
    renderExecutiveAndProblem(report),
    renderIdeaDna(report.ideaDna),
    renderExistingSolutions(report),
    renderPriorArt(report.priorArt || [], report.priorArtAnalysis, evidenceByReference, report.excludedEvidence || []),
    renderGaps(report.gapAnalysis || [], evidenceByReference),
    renderRealityCheck(report.realityCheck),
    renderResources(report.resourceBridge, evidenceByReference),
    renderInnovationEngine(report.innovation, evidenceByReference),
    renderSystemArchitecture(report),
    renderBlueprint(report.blueprint),
    renderUniqueFeatures(report.geminiAnalysis),
    renderEvidenceNotes(report.evidenceClassification, report.warnings || []),
    renderExecutionTrace(report.workflowEvents || [])
  );

  reportElement.append(topbar, header, metrics, nav, modules);
  reportElement.classList.remove("hidden");
  reportElement.scrollIntoView({ behavior: "smooth", block: "start" });
  header.focus({ preventScroll: true });
}

function renderExecutiveAndProblem(report) {
  const executive = createModule("executive-summary", "EXEC", "Executive Summary", "Overall finding and decision context");
  const analysis = report.geminiAnalysis || {};
  executive.body.append(createParagraph(analysis.executiveSummary || report.ideaDna.summary));

  const problem = createModule("problem-definition", "01", "Problem Definition", "Core problem, users, and proposed mechanism");
  problem.body.append(renderFieldGrid([
    ["Problem", analysis.problemDefinition || report.ideaDna.problem],
    ["Target users", report.ideaDna.targetUsers],
    ["Technical mechanism", report.ideaDna.coreMechanism]
  ]));
  const wrapper = document.createElement("div");
  wrapper.append(executive.element, problem.element);
  return wrapper;
}

function renderExistingSolutions(report) {
  const section = createModule("existing-solutions", "03", "Existing Solutions & Comparison",
    "Top 4 relevant prior-art solutions with structured comparisons");
  const analysis = report.geminiAnalysis || {};
  if (analysis.existingSolutionsComparison) {
    section.body.append(createParagraph(analysis.existingSolutionsComparison));
  }
  if (analysis.limitationsAndDrawbacks) {
    section.body.append(createParagraph(analysis.limitationsAndDrawbacks));
  }
  if (analysis.innovationOpportunities) {
    section.body.append(createSubheading("Innovation opportunities"));
    section.body.append(createParagraph(analysis.innovationOpportunities));
  }

  const topSolutions = (report.priorArt || []).slice(0, 4);
  if (!topSolutions.length) {
    section.body.append(createEmptyState(
      "No existing solution records were retrieved to build a sourced comparison."));
    return section.element;
  }

  const list = document.createElement("div");
  list.className = "solution-comparison-list";
  topSolutions.forEach((record, index) => {
    const ref = evidenceReference(record);
    const approach = (report.priorArtAnalysis?.approaches || [])
      .find(item => ref === item.evidenceReference);

    const card = document.createElement("article");
    card.className = "solution-comparison-card";

    const header = document.createElement("div");
    header.className = "solution-comparison-header";

    const heading = document.createElement("h4");
    heading.className = "solution-comparison-heading";
    heading.textContent = `${index + 1}. ${record.title || "Retrieved existing solution"}`;
    header.append(heading);

    const meta = document.createElement("div");
    meta.className = "solution-comparison-meta";
    const metaText = [record.sourceType, record.source, record.publicationDate || record.year]
      .filter(Boolean).join(" · ");
    if (metaText) {
      const span = document.createElement("span");
      span.textContent = metaText;
      meta.append(span);
    }
    meta.append(createReferenceLink(ref, record));
    header.append(meta);
    card.append(header);

    const subsections = document.createElement("div");
    subsections.className = "solution-subsections";
    const details = [
      ["Overview", record.description || "Overview details require review of the original source document."],
      ["Key Features", record.technicalMechanism || approach?.existingApproach || "Key technical features require review of the original source."],
      ["Advantages", approach?.similarity || "Relevant strengths and shared capabilities require source review."],
      ["Limitations", approach?.limitation || "Specific limitations are not established by the retrieved excerpt."],
      ["Comparison with PatentPulse", approach?.difference || "PatentPulse synthesizes sourced prior art into structured gap hypotheses, feasibility risks, and an implementation blueprint."]
    ];
    for (const [subheading, text] of details) {
      const block = document.createElement("div");
      block.className = "solution-subsection";
      const h5 = document.createElement("h5");
      h5.className = "solution-subheading";
      h5.textContent = subheading;
      const p = document.createElement("p");
      p.className = "solution-subtext";
      p.textContent = text;
      block.append(h5, p);
      subsections.append(block);
    }

    card.append(subsections);
    list.append(card);
  });

  section.body.append(list);
  return section.element;
}

function renderInnovationEngine(innovation, evidenceByReference) {
  const section = createModule("innovation-engine", "05", "Divergent Innovation, Critic & Novelty Screening",
    "Independent concept generation, feasibility critique, and prior-art screening");
  const generated = innovation?.generated || [];
  const selected = innovation?.selected || [];
  const conceptsToShow = selected.length ? selected : generated;
  if (!innovation || !conceptsToShow.length) {
    section.body.append(createEmptyState(innovation?.engineNote ||
      "No divergent innovation concepts were generated for this run."));
    return section.element;
  }
  if (innovation.engineNote) {
    section.body.append(createParagraph(
      `${innovation.creativeProvider ? innovation.creativeProvider + ": " : ""}${innovation.engineNote}`));
  }

  const selectedIds = new Set(selected.map(item => item.id));
  const critiquesById = new Map((innovation.critiques || []).map(item => [item.conceptId, item]));
  const screeningsById = new Map((innovation.screenings || []).map(item => [item.conceptId, item]));

  const list = document.createElement("div");
  list.className = "comparison-list";
  for (const concept of conceptsToShow) {
    const critique = critiquesById.get(concept.id);
    const screening = screeningsById.get(concept.id);

    const card = document.createElement("article");
    card.className = "comparison-card";

    const title = document.createElement("h4");
    title.className = "comparison-title";
    title.textContent = concept.name || "Generated innovation concept";

    const statusBadge = document.createElement("span");
    statusBadge.className = selectedIds.has(concept.id) ? "confidence confidence-high" : "confidence";
    statusBadge.textContent = critique?.verdict || (selectedIds.has(concept.id) ? "ACCEPT" : "CANDIDATE");
    title.append(statusBadge);

    if (screening?.similarityLevel) {
      const noveltyBadge = document.createElement("span");
      noveltyBadge.className = "hypothesis-label";
      noveltyBadge.textContent = `Prior-art overlap: ${screening.similarityLevel}`;
      title.append(noveltyBadge);
    }
    card.append(title);

    const grid = document.createElement("div");
    grid.className = "detail-grid";
    grid.append(
      labeledBlock("First principles", concept.firstPrinciples),
      labeledBlock("Technical mechanism", concept.mechanism),
      labeledBlock("Why existing solutions fall short", concept.whyExistingInsufficient),
      labeledBlock("Components & feasibility", [
        (concept.components || []).length ? `Components: ${concept.components.join(", ")}` : "",
        concept.feasibility ? `Feasibility: ${concept.feasibility}` : "",
        (concept.risks || []).length ? `Risks: ${concept.risks.join("; ")}` : ""
      ].filter(Boolean).join(" | ") || "Feasibility details not returned."),
      labeledBlock("Novelty screening", screening
        ? `${screening.differentiator || ""}${screening.sharedMechanism ? " Closest retrieved record: " + screening.sharedMechanism : ""}${(screening.evidenceGaps || []).length ? " (" + screening.evidenceGaps.join(" ") + ")" : ""}`
        : "Not screened against retrieved records.")
    );
    if (critique) {
      const avgScore = [critique.noveltyScore, critique.mechanismScore, critique.feasibilityScore]
        .filter(n => typeof n === "number");
      const scoreText = avgScore.length
        ? `${(avgScore.reduce((a, b) => a + b, 0) / avgScore.length).toFixed(1)}/5`
        : "N/A";
      grid.append(
        labeledBlock(`Critic evaluation (avg ${scoreText})`, critique.reasoning),
        labeledBlock("Requested refinements", critique.improvement || "No additional refinements noted.")
      );
    }
    card.append(grid);

    const refs = (screening?.relatedEvidenceReferences || []).length
      ? screening.relatedEvidenceReferences
      : (concept.evidenceReferences || []);
    if (refs.length) {
      const refWrap = document.createElement("div");
      refWrap.className = "resource-meta";
      for (const ref of refs.slice(0, 4)) {
        refWrap.append(createReferenceLink(ref, evidenceByReference.get(ref)));
      }
      card.append(refWrap);
    }
    list.append(card);
  }
  section.body.append(list);
  section.body.append(createNote(
    "Automated novelty screening compares concepts against retrieved records only; it is not a legal patentability determination."));
  return section.element;
}

function renderSystemArchitecture(report) {
  const section = createModule("system-architecture", "09", "Proposed System Architecture",
    "Architecture boundaries and technology choices");
  const blueprint = report.blueprint;
  if (!blueprint) {
    section.body.append(createEmptyState("No architecture recommendations were returned."));
    return section.element;
  }
  section.body.append(renderFieldGrid([
    ["Architecture recommendations", blueprint.architectureRecommendations],
    ["Technology stack", blueprint.technologyStack],
    ["MVP plan", blueprint.mvpPlan],
    ["Future improvements", blueprint.futureImprovements]
  ]));
  return section.element;
}

function renderUniqueFeatures(geminiAnalysis) {
  const section = createModule("unique-features", "14", "Unique Features to Add",
    "Differentiation grounded in identified limitations and research-gap hypotheses");
  const features = geminiAnalysis?.uniqueFeatures || [];
  if (!features.length) {
    section.body.append(createEmptyState(
      "No grounded unique-feature recommendations were returned. Insufficient evidence must not be filled with invented features."));
    return section.element;
  }
  const grid = document.createElement("div");
  grid.className = "unique-feature-grid";
  for (const feature of features) {
    const card = document.createElement("article");
    card.className = "unique-feature-card";
    const title = document.createElement("h4");
    title.textContent = feature.name || "Unnamed feature";
    if (feature.provenance) {
      const badge = document.createElement("span");
      badge.className = feature.provenance === "CRITIC_RETAINED"
        ? "confidence confidence-high"
        : feature.provenance === "CRITIC_REVISED"
          ? "confidence confidence-medium"
          : "confidence";
      badge.textContent = feature.provenance.replaceAll("_", " ");
      title.append(document.createTextNode(" "), badge);
    }
    card.append(title);
    card.append(renderFieldGrid([
      ["What it does", feature.description],
      ["Problem solved", feature.problemSolved],
      ["Gap or limitation addressed", feature.gapAddressed],
      ["Why it improves the project", feature.improvement],
      ["Practical implementation", feature.implementation],
      ["Complexity", feature.complexity],
      ["Dependencies", feature.dependencies],
      ["Suggested validation", feature.validationMethod]
    ]));
    grid.append(card);
  }
  section.body.append(grid);
  return section.element;
}

function renderIdeaDna(idea) {
  const section = createModule("idea-dna", "01", "Idea DNA Analyzer", "Problem framing and searchable technical concepts");
  const classifications = new Map((idea.fieldClassifications || []).map(field => [field.field, field]));
  const fields = [
    ["problem_definition", "Core problem", idea.problem],
    ["target_users", "Target users", idea.targetUsers],
    ["technical_mechanism", "Proposed mechanism", idea.coreMechanism],
    ["core_solution", "Core solution", idea.coreSolution || idea.coreMechanism],
    ["key_components", "Key technical components", idea.keyTechnicalComponents],
    ["value_proposition", "Value proposition", idea.valueProposition],
    ["existing_alternatives", "Existing alternatives to investigate", idea.existingAlternatives],
    ["innovation_claims", "Innovation claims to evaluate", idea.mainInnovationClaims],
    ["searchable_concepts", "Searchable technical concepts", idea.searchableTechnicalConcepts],
    ["research_queries", "Research queries", idea.researchQueries]
  ];
  const grid = document.createElement("div");
  grid.className = "field-grid";
  for (const [fieldName, label, value] of fields) {
    if (!value || (Array.isArray(value) && !value.length)) continue;
    const card = document.createElement("div");
    card.className = "field-card";
    const labelElement = document.createElement("span");
    labelElement.className = "field-label";
    labelElement.textContent = label;
    const classification = classifications.get(fieldName);
    if (classification) {
      const badge = document.createElement("span");
      badge.className = `classification-badge ${classification.classification === "Explicitly stated"
        ? "classification-explicit"
        : classification.classification === "Needs clarification"
          ? "classification-clarification"
          : "classification-inferred"}`;
      badge.textContent = classification.classification;
      labelElement.append(document.createTextNode(" "), badge);
    }
    card.append(labelElement);
    if (Array.isArray(value)) card.append(renderTagList(value));
    else {
      const text = document.createElement("div");
      text.className = "field-value";
      text.textContent = value;
      card.append(text);
    }
    if (classification?.rationale) card.append(createNote(classification.rationale));
    grid.append(card);
  }
  section.body.append(grid);
  const note = createNote(idea.summary?.startsWith("AI semantic interpretation")
    ? "The configured AI provider semantically interpreted the complete idea. Inferred details are interpretations, not verified facts."
    : "Deterministic fallback was used because no configured AI provider completed semantic analysis.");
  section.body.append(note);
  return section.element;
}

function renderPriorArt(records, analysis, evidenceByReference, excluded = []) {
  const section = createModule("prior-art", "02", "Prior-Art Intelligence", "Retrieved research and patent records");
  if (records.length) {
    const sourceList = document.createElement("div");
    sourceList.className = "source-list";
    for (const record of records) sourceList.append(renderEvidence(record));
    section.body.append(sourceList);
  } else {
    section.body.append(createEmptyState("No source records were retrieved. This is not evidence that no prior art exists."));
  }

  const approaches = analysis?.approaches || [];
  const heading = createSubheading("Heuristic evidence comparisons");
  section.body.append(heading);
  if (approaches.length) {
    const list = document.createElement("div");
    list.className = "comparison-list";
    for (const approach of approaches) {
      const card = document.createElement("article");
      card.className = "comparison-card";
      const title = document.createElement("h4");
      title.className = "comparison-title";
      title.textContent = approach.existingApproach || "Retrieved approach";
      const source = evidenceByReference.get(approach.evidenceReference);
      title.append(createReferenceLink(approach.evidenceReference, source));
      const fields = document.createElement("div");
      fields.className = "comparison-fields";
      fields.append(
        labeledBlock("Similarity", approach.similarity),
        labeledBlock("Difference", approach.difference),
        labeledBlock("Limitations", approach.limitation)
      );
      card.append(title, fields);
      list.append(card);
    }
    section.body.append(list);
  } else {
    section.body.append(createEmptyState("No evidence comparisons were produced for the retrieved records."));
  }
  if (analysis?.interpretationNotice) {
    section.body.append(createNote(analysis.interpretationNotice));
  }
  if (excluded.length) {
    const details = document.createElement("details");
    details.className = "source-card";
    const summary = document.createElement("summary");
    const span = document.createElement("span");
    span.className = "source-title";
    span.textContent = `Excluded irrelevant or lower-ranked records (${excluded.length})`;
    summary.append(span);
    const body = document.createElement("div");
    body.className = "source-detail";
    const ul = document.createElement("ul");
    for (const item of excluded) {
      const li = document.createElement("li");
      li.textContent = `${item.title || item.reference} [${item.source || "Source"}, score ${item.relevanceScore}] — ${item.reason}`;
      ul.append(li);
    }
    body.append(ul);
    details.append(summary, body);
    section.body.append(details);
  }
  return section.element;
}

function renderEvidence(record) {
  const details = document.createElement("details");
  details.className = "source-card";
  const summary = document.createElement("summary");
  const main = document.createElement("span");
  main.className = "source-summary-main";
  const title = document.createElement("span");
  title.className = "source-title";
  title.textContent = record.title || "Untitled retrieved record";
  const meta = document.createElement("span");
  meta.className = "source-meta";
  meta.textContent = [
    record.sourceType,
    record.organization,
    record.source,
    record.publicationDate || record.year,
    record.authors?.length ? `By ${record.authors.join(", ")}` : ""
  ].filter(Boolean).join(" · ") || "Retrieved source";
  main.append(title, meta);
  const toggle = document.createElement("span");
  toggle.className = "source-toggle";
  toggle.textContent = "⌄";
  toggle.setAttribute("aria-hidden", "true");
  summary.append(main, toggle);

  const content = document.createElement("div");
  content.className = "source-detail";
  if (record.description) {
    const description = document.createElement("p");
    description.textContent = record.description;
    content.append(description);
  }
  if (record.filingDate) {
    content.append(labeledBlock("Filing date", record.filingDate));
  }
  if (record.doi) {
    const doiUrl = /^https?:\/\//i.test(record.doi)
      ? record.doi
      : `https://doi.org/${encodeURIComponent(record.doi)}`;
    const doiLink = createSourceLink(doiUrl, `DOI: ${record.doi}`);
    if (doiLink) content.append(doiLink);
  }
  const link = createSourceLink(record.url, record.source || "Open original source");
  if (link) content.append(link);
  details.append(summary, content);
  return details;
}

function renderGaps(gaps, evidenceByReference) {
  const section = createModule("innovation-gaps", "03", "Innovation Gap Mapper", "Evidence-linked hypotheses, not novelty conclusions");
  if (!gaps.length) {
    section.body.append(createEmptyState("No gap hypotheses were returned for this research run."));
    return section.element;
  }
  const list = document.createElement("div");
  list.className = "gap-list";
  for (const gap of gaps) {
    const card = document.createElement("article");
    card.className = "gap-card";
    const title = document.createElement("h4");
    title.className = "gap-title";
    title.textContent = `${gap.id || "Gap"} · ${gap.description || "Unspecified research gap"}`;
    const hypothesis = document.createElement("span");
    hypothesis.className = "hypothesis-label";
    hypothesis.textContent = (gap.status || "research hypothesis").replaceAll("_", " ");
    const confidence = document.createElement("span");
    const confidenceValue = (gap.confidence || "low").toLowerCase();
    confidence.className = `confidence confidence-${confidenceValue}`;
    confidence.textContent = `${gap.confidence || "LOW"} confidence`;
    title.append(hypothesis, confidence);
    const rationale = labeledBlock("Why current approaches may be insufficient", gap.whyInsufficient);
    const direction = labeledBlock("Recommended direction", gap.recommendedDirection);
    card.append(title, rationale, direction);
    const references = document.createElement("div");
    references.className = "gap-reference-row";
    const label = document.createElement("span");
    label.className = "gap-reference-label";
    label.textContent = "Evidence references";
    references.append(label);
    const ids = gap.evidenceReferences || [];
    if (ids.length) {
      for (const id of ids) {
        const chip = createReferenceLink(id, evidenceByReference.get(id));
        references.append(chip);
      }
    } else {
      const empty = document.createElement("span");
      empty.className = "reference-chip";
      empty.textContent = "No retrieved reference";
      references.append(empty);
    }
    card.append(references);
    list.append(card);
  }
  section.body.append(list);
  return section.element;
}

function renderRealityCheck(reality) {
  const section = createModule("reality-check", "04", "Reality Check Engine", "Qualitative feasibility and engineering unknowns");
  if (!reality) {
    section.body.append(createEmptyState("No structured feasibility assessment was returned."));
    return section.element;
  }
  const ratings = document.createElement("div");
  ratings.className = "rating-row";
  ratings.append(
    ratingCard("Technical complexity", reality.technicalComplexity, reality.complexityRationale),
    ratingCard("Prototype feasibility", reality.prototypeFeasibility, reality.feasibilityRationale)
  );
  const details = document.createElement("div");
  details.className = "detail-grid";
  details.append(
    listDetail("Required technologies", reality.requiredTechnologies),
    listDetail("Hardware dependencies", reality.hardwareDependencies),
    listDetail("Software dependencies", reality.softwareDependencies),
    listDetail("Implementation risks", (reality.implementationRisks || []).map(risk =>
      `${risk.id} · ${risk.severity}: ${risk.description}`)),
    listDetail("Integration challenges", reality.integrationChallenges),
    listDetail("Security and scalability", reality.securityAndScalabilityConcerns),
    listDetail("Unknowns for real-world validation", reality.realWorldUnknowns)
  );
  section.body.append(ratings, details, createNote("These are qualitative engineering estimates. No test results or validated performance are claimed."));
  return section.element;
}

function renderResources(resourceBridge, evidenceByReference) {
  const section = createModule("resource-bridge", "05", "ResourceBridge", "Practical development resources and skills");
  const resources = resourceBridge?.resources || [];
  if (!resources.length) {
    section.body.append(createEmptyState("No resource suggestions were returned."));
  } else {
    const list = document.createElement("div");
    list.className = "resource-list";
    for (const resource of resources) {
      const card = document.createElement("article");
      card.className = "resource-item";
      const title = document.createElement("h4");
      title.className = "resource-title";
      title.textContent = resource.name || "Unspecified resource";
      const category = document.createElement("span");
      category.className = "resource-category";
      category.textContent = resource.category || "Resource";
      title.append(category);
      const purpose = document.createElement("p");
      purpose.textContent = resource.purpose || "";
      card.append(title, purpose);
      if (resource.alternatives?.length) {
        card.append(labeledBlock("Alternatives", resource.alternatives.join("; ")));
      }
      const refs = resource.evidenceReferences || [];
      const urls = new Set(resource.sourceUrls || []);
      for (const ref of refs) {
        const evidence = evidenceByReference.get(ref);
        if (evidence?.url) urls.add(evidence.url);
      }
      if (refs.length || urls.size) {
        const metadata = document.createElement("div");
        metadata.className = "resource-meta";
        for (const ref of refs) {
          metadata.append(createReferenceLink(ref, evidenceByReference.get(ref)));
        }
        for (const url of urls) {
          if (!isHttpUrl(url)) continue;
          metadata.append(createSourceLink(url, "Retrieved source"));
        }
        card.append(metadata);
      }
      list.append(card);
    }
    section.body.append(list);
  }
  if (resourceBridge?.skillsRequired?.length) {
    section.body.append(labeledBlock("Skills required", resourceBridge.skillsRequired.join("; ")));
  }
  if (resourceBridge?.availabilityNotice) {
    section.body.append(createNote(resourceBridge.availabilityNotice));
  } else {
    section.body.append(createNote("Supplier prices and availability have not been verified."));
  }
  return section.element;
}

function renderBlueprint(blueprint) {
  const section = createModule("blueprint", "06", "Innovation Blueprint Generator", "Phases traceable to research gaps and feasibility findings");
  if (!blueprint) {
    section.body.append(createEmptyState("No structured blueprint was returned."));
    return section.element;
  }
  section.body.append(
    labeledBlock("Architecture recommendations", (blueprint.architectureRecommendations || []).join("; ")),
    labeledBlock("Suggested technology stack", (blueprint.technologyStack || []).join("; "))
  );
  if (blueprint.phases?.length) {
    const phases = document.createElement("div");
    phases.className = "phase-list";
    for (const phase of blueprint.phases) {
      const card = document.createElement("article");
      card.className = "phase-card";
      const title = document.createElement("h4");
      title.className = "phase-title";
      title.textContent = `${phase.id || "Phase"} · ${phase.title || "Development phase"}`;
      const milestone = document.createElement("p");
      milestone.className = "phase-milestone";
      milestone.textContent = `Milestone: ${phase.milestone || "Not specified"}`;
      const blocks = document.createElement("div");
      blocks.className = "phase-sections";
      blocks.append(
        listDetail("Tasks", phase.tasks),
        listDetail("Dependencies", phase.dependencies),
        listDetail("Testing strategy", phase.testingStrategy),
        listDetail("Gap references", phase.gapReferences),
        listDetail("Feasibility references", phase.feasibilityReferences)
      );
      card.append(title, milestone, blocks);
      phases.append(card);
    }
    section.body.append(phases);
  } else {
    section.body.append(createEmptyState("No development phases were returned."));
  }
  const mvp = document.createElement("div");
  mvp.className = "mvp-card";
  const mvpTitle = document.createElement("h4");
  mvpTitle.textContent = "MVP implementation plan";
  const mvpText = document.createElement("p");
  mvpText.textContent = blueprint.mvpPlan || "No MVP plan was returned.";
  mvp.append(mvpTitle, mvpText);
  section.body.append(mvp);
  if (blueprint.futureImprovements?.length) {
    section.body.append(listDetail("Future improvements", blueprint.futureImprovements));
  }
  return section.element;
}

function renderEvidenceNotes(classification, warnings) {
  const section = createModule("evidence-notes", "07", "Evidence, uncertainty & limitations", "How to interpret this report");
  if (classification) {
    const rows = [
      ["Retrieved evidence", classification.retrievedEvidence],
      ["Deterministic interpretation", classification.aiInterpretation],
      ["Research-gap hypotheses", classification.researchGapHypotheses],
      ["Engineering estimates", classification.engineeringEstimates],
      ["Recommendations", classification.recommendations]
    ];
    for (const [label, value] of rows) {
      if (value) section.body.append(labeledBlock(label, value));
    }
  }
  if (warnings.length) {
    const warningHeading = createSubheading("Source coverage and warnings");
    const list = document.createElement("ul");
    list.className = "simple-list";
    for (const warning of warnings) {
      const item = document.createElement("li");
      item.textContent = warning;
      list.append(item);
    }
    section.body.append(warningHeading, list);
  } else if (!classification) {
    section.body.append(createEmptyState("No additional evidence notes were returned."));
  }
  section.body.append(createNote("This research discovery output is not legal advice or a patentability opinion."));
  return section.element;
}

function renderExecutionTrace(events) {
  const section = createModule("execution-trace", "08", "Actual agent execution trace", "Events reported by the backend workflow");
  if (!events.length) {
    section.body.append(createEmptyState("No backend workflow events were included in the report."));
    return section.element;
  }
  const list = document.createElement("div");
  list.className = "report-trace";
  for (const event of events) {
    const row = document.createElement("article");
    row.className = "trace-entry";
    const sequence = document.createElement("span");
    sequence.className = "trace-sequence";
    sequence.textContent = String(event.sequence ?? "");
    const body = document.createElement("div");
    body.className = "trace-entry-body";
    const title = document.createElement("div");
    title.className = "trace-entry-title";
    const stage = document.createElement("span");
    stage.textContent = moduleLabels[event.stage] || event.stage || "Workflow event";
    const action = document.createElement("span");
    action.textContent = formatAction(event.action);
    const status = document.createElement("span");
    status.className = event.status === "failed" ? "status-error" : "";
    status.textContent = event.status || "recorded";
    title.append(stage, action, status);
    const observation = document.createElement("div");
    observation.className = "trace-entry-meta";
    observation.textContent = event.observation || "";
    body.append(title, observation);
    const metadata = [
      event.tool && `Tool: ${event.tool}`,
      event.query && `Query: ${event.query}`,
      `${Number(event.resultsReceived) || 0} result(s)`,
      event.repeatReason && `Decision: ${event.repeatReason}`
    ].filter(Boolean);
    if (metadata.length) {
      const line = document.createElement("div");
      line.className = "trace-entry-meta";
      line.textContent = metadata.join(" · ");
      body.append(line);
    }
    const time = document.createElement("time");
    time.className = "trace-entry-time";
    time.textContent = formatTimestamp(event.timestamp);
    if (event.timestamp) time.dateTime = event.timestamp;
    body.append(time);
    row.append(sequence, body);
    list.append(row);
  }
  section.body.append(list);
  return section.element;
}

function createModule(id, number, title, kicker) {
  const element = document.createElement("section");
  element.className = "report-module";
  element.id = id;
  element.setAttribute("aria-labelledby", `${id}-heading`);
  const header = document.createElement("div");
  header.className = "module-header";
  const titleWrap = document.createElement("div");
  titleWrap.className = "module-title-wrap";
  const index = document.createElement("span");
  index.className = "module-index";
  index.textContent = number;
  const labels = document.createElement("div");
  const kickerElement = document.createElement("p");
  kickerElement.className = "module-kicker";
  kickerElement.textContent = kicker;
  const heading = document.createElement("h3");
  heading.className = "module-heading";
  heading.id = `${id}-heading`;
  heading.textContent = title;
  labels.append(kickerElement, heading);
  titleWrap.append(index, labels);
  header.append(titleWrap);
  const body = document.createElement("div");
  body.className = "module-content";
  element.append(header, body);
  return { element, body };
}

function createParagraph(text) {
  const paragraph = document.createElement("p");
  paragraph.className = "report-prose";
  paragraph.textContent = text || "";
  return paragraph;
}

function renderFieldGrid(fields) {
  const grid = document.createElement("div");
  grid.className = "field-grid";
  for (const [label, value] of fields) {
    const values = Array.isArray(value) ? value : value ? [value] : [];
    if (!values.length) continue;
    const card = document.createElement("div");
    card.className = "field-card";
    const labelElement = document.createElement("span");
    labelElement.className = "field-label";
    labelElement.textContent = label;
    card.append(labelElement);
    if (Array.isArray(value)) {
      card.append(renderTagList(values));
    } else {
      const text = document.createElement("div");
      text.className = "field-value";
      text.textContent = value;
      card.append(text);
    }
    grid.append(card);
  }
  return grid;
}

function renderTagList(values) {
  const list = document.createElement("div");
  list.className = "tag-list";
  for (const value of values) {
    const tag = document.createElement("span");
    tag.className = "report-tag";
    tag.textContent = value;
    list.append(tag);
  }
  return list;
}

function ratingCard(label, value, rationale) {
  const card = document.createElement("div");
  card.className = "rating-card";
  const labelElement = document.createElement("span");
  labelElement.className = "rating-name";
  labelElement.textContent = label;
  const rating = document.createElement("span");
  const normalized = String(value || "UNASSESSED").toLowerCase();
  rating.className = `rating-pill rating-${normalized}`;
  rating.textContent = value || "UNASSESSED";
  const reason = document.createElement("span");
  reason.className = "rating-rationale";
  reason.textContent = rationale || "No explanation was returned.";
  card.append(labelElement, rating, reason);
  return card;
}

function listDetail(title, values) {
  const block = document.createElement("div");
  block.className = "detail-block";
  const heading = document.createElement("h4");
  heading.textContent = title;
  block.append(heading);
  const items = (values || []).filter(value => value !== null && value !== undefined && String(value).trim());
  if (!items.length) {
    const text = document.createElement("p");
    text.textContent = "None reported.";
    block.append(text);
    return block;
  }
  const list = document.createElement("ul");
  for (const value of items) {
    const item = document.createElement("li");
    item.textContent = value;
    list.append(item);
  }
  block.append(list);
  return block;
}

function labeledBlock(label, value) {
  const block = document.createElement("div");
  block.className = "field-card";
  const labelElement = document.createElement("span");
  labelElement.className = "field-label";
  labelElement.textContent = label;
  const text = document.createElement("div");
  text.className = "field-value";
  text.textContent = value || "Not reported.";
  block.append(labelElement, text);
  return block;
}

function createSubheading(text) {
  const heading = document.createElement("h4");
  heading.className = "module-kicker";
  heading.textContent = text;
  return heading;
}

function createNote(text) {
  const note = document.createElement("p");
  note.className = "source-note";
  note.textContent = text;
  return note;
}

function createEmptyState(text) {
  const empty = document.createElement("p");
  empty.className = "empty-module";
  empty.textContent = text;
  return empty;
}

function createReferenceLink(reference, evidence) {
  if (evidence?.url && isHttpUrl(evidence.url)) {
    const link = document.createElement("a");
    link.className = "reference-chip";
    link.setAttribute("href", evidence.url);
    link.target = "_blank";
    link.rel = "noopener noreferrer";
    link.textContent = reference || "Retrieved source";
    link.setAttribute("aria-label", `Open retrieved source ${reference}`);
    return link;
  }
  const chip = document.createElement("span");
  chip.className = "reference-chip";
  chip.textContent = reference || "Unreferenced";
  return chip;
}

function createSourceLink(url, label) {
  if (!url || !isHttpUrl(url)) return null;
  const link = document.createElement("a");
  link.className = "source-link";
  link.setAttribute("href", url);
  link.target = "_blank";
  link.rel = "noopener noreferrer";
  link.textContent = label;
  link.setAttribute("aria-label", `${label}: ${url}`);
  return link;
}

function isHttpUrl(value) {
  try {
    const url = new URL(value);
    return url.protocol === "https:" || url.protocol === "http:";
  } catch {
    return false;
  }
}

function evidenceReference(record) {
  return `${record.source || "Source"}:${record.id || ""}`;
}

function metricChip(label, value) {
  const chip = document.createElement("span");
  chip.className = "metric-chip";
  const strong = document.createElement("strong");
  strong.textContent = String(value);
  chip.append(strong, document.createTextNode(label));
  return chip;
}

function createButton(label, className, action) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = className;
  button.textContent = label;
  button.addEventListener("click", action);
  return button;
}

function exportReport(report, jobId) {
  const content = JSON.stringify(report, null, 2);
  const blob = new Blob([content], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = `patentpulse-report-${jobId.slice(0, 8)}.json`;
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function readJson(response) {
  try {
    return await response.json();
  } catch {
    return { error: `The backend returned an unreadable response (${response.status}).` };
  }
}

function formatAction(action) {
  return String(action || "event").replaceAll("_", " ");
}

function formatTimestamp(value) {
  if (!value) return "Time not reported";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

function delay(milliseconds) {
  return new Promise(resolve => window.setTimeout(resolve, milliseconds));
}

class WorkflowFailedError extends Error {}

function hideReport() {
  reportElement.replaceChildren();
  reportElement.classList.add("hidden");
}

function openAuthDialog(tab) {
  const dialog = document.querySelector("#auth-dialog");
  setAuthTab(tab);
  document.querySelector("#auth-notice").textContent =
    "Authentication is not configured. Credentials will not be sent or stored.";
  if (!dialog.open) dialog.showModal();
}

function setAuthTab(tab) {
  const login = tab !== "signup";
  const loginTab = document.querySelector("#login-tab");
  const signupTab = document.querySelector("#signup-tab");
  const loginForm = document.querySelector("#login-form");
  const signupForm = document.querySelector("#signup-form");
  loginTab.classList.toggle("active", login);
  signupTab.classList.toggle("active", !login);
  loginTab.setAttribute("aria-selected", String(login));
  signupTab.setAttribute("aria-selected", String(!login));
  loginForm.classList.toggle("hidden", !login);
  signupForm.classList.toggle("hidden", login);
  document.querySelector("#auth-title").textContent = login ? "Welcome back" : "Create your account";
  document.querySelector("#auth-description").textContent = login
    ? "Sign-in is a UI preview. No authentication service is connected."
    : "Account creation is a UI preview. No authentication service is connected.";
}

function handleAuthPreview(event) {
  event.preventDefault();
  const form = event.currentTarget;
  const email = form.querySelector('input[type="email"]')?.value.trim();
  document.querySelector("#auth-notice").textContent =
    "UI preview: this is not secure authentication. No password was sent or stored.";
  state.loggedIn = true;
  event.currentTarget.reset();
  closeAuthDialog();
  showDashboard(email || "Researcher");
}

function showDashboard(displayName) {
  state.loggedIn = true;
  document.querySelectorAll(".landing-section").forEach(section => section.classList.add("hidden"));
  document.querySelector(".source-ribbon")?.classList.add("hidden");
  document.querySelector(".main-nav")?.classList.add("hidden");
  document.querySelector("#workspace").classList.remove("hidden");
  document.querySelector("#header-login").classList.add("hidden");
  document.querySelector("#header-signup").classList.add("hidden");
  document.querySelector("#header-logout").classList.remove("hidden");
  document.querySelector("#workspace").scrollIntoView({ behavior: "smooth", block: "start" });
  checkHealth();
  renderRecentJobs();
}

function showLanding() {
  state.loggedIn = false;
  document.querySelectorAll(".landing-section").forEach(section => section.classList.remove("hidden"));
  document.querySelector(".source-ribbon")?.classList.remove("hidden");
  document.querySelector(".main-nav")?.classList.remove("hidden");
  document.querySelector("#workspace").classList.add("hidden");
  document.querySelector("#header-login").classList.remove("hidden");
  document.querySelector("#header-signup").classList.remove("hidden");
  document.querySelector("#header-logout").classList.add("hidden");
  hideReport();
  window.scrollTo({ top: 0, behavior: "smooth" });
}

function logout() {
  showLanding();
}

function closeAuthDialog() {
  document.querySelector("#auth-dialog").close();
}

function resetAuthDialog() {
  document.querySelector("#login-form").reset();
  document.querySelector("#signup-form").reset();
  document.querySelector("#auth-notice").textContent =
    "Authentication is not configured. Credentials will not be sent or stored.";
}
