package com.patentpulse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

final class WorkflowJobStore {
    private static final Logger LOGGER = Logger.getLogger(WorkflowJobStore.class.getName());
    private static final int MAX_RETAINED_JOBS = 100;

    private final ConcurrentHashMap<String, Job> jobs = new ConcurrentHashMap<>();

    synchronized ResearchJobAccepted start(String idea, AgentOrchestrator agent) {
        String validatedIdea = AgentOrchestrator.validateIdea(idea);
        pruneCompletedJobs();
        if (jobs.size() >= MAX_RETAINED_JOBS) {
            throw new WorkflowCapacityException("Research queue is full. Wait for active workflows to finish and retry.");
        }
        String id = UUID.randomUUID().toString();
        Job job = new Job(id);
        jobs.put(id, job);
        CompletableFuture.runAsync(() -> execute(job, validatedIdea, agent));
        return new ResearchJobAccepted(id, "accepted");
    }

    ResearchJobSnapshot get(String id) {
        Job job = jobs.get(id);
        return job == null ? null : job.snapshot();
    }

    private void execute(Job job, String idea, AgentOrchestrator agent) {
        job.setStatus("running");
        try {
            ResearchReport report = agent.research(idea, job::addEvent);
            job.complete(report);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            job.fail("Research workflow was interrupted. Please retry.");
        } catch (IOException | IllegalArgumentException exception) {
            job.fail(exception.getMessage());
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Unexpected research workflow failure for job " + job.id(), exception);
            job.fail("Research workflow failed unexpectedly. Check application logs.");
        }
    }

    private void pruneCompletedJobs() {
        if (jobs.size() < MAX_RETAINED_JOBS) {
            return;
        }
        jobs.values().stream().filter(Job::isFinished)
                .sorted((first, second) -> Long.compare(first.createdAt(), second.createdAt()))
                .limit(Math.max(1, jobs.size() - MAX_RETAINED_JOBS + 1L))
                .forEach(job -> jobs.remove(job.id(), job));
    }

    private static final class Job {
        private final String id;
        private final long createdAt = System.currentTimeMillis();
        private final List<WorkflowEvent> events = new ArrayList<>();
        private String status = "accepted";
        private ResearchReport report;
        private String error;

        private Job(String id) {
            this.id = id;
        }

        private synchronized void setStatus(String status) {
            this.status = status;
        }

        private synchronized void addEvent(WorkflowEvent event) {
            events.add(event);
        }

        private synchronized void complete(ResearchReport report) {
            this.report = report;
            this.status = "completed";
        }

        private synchronized void fail(String error) {
            this.error = error == null || error.isBlank() ? "Research workflow failed." : error;
            this.status = "failed";
        }

        private synchronized ResearchJobSnapshot snapshot() {
            String currentStage = events.isEmpty() ? status : events.get(events.size() - 1).stage();
            return new ResearchJobSnapshot(id, status, currentStage, List.copyOf(events), report, error);
        }

        private synchronized boolean isFinished() {
            return "completed".equals(status) || "failed".equals(status);
        }

        private String id() {
            return id;
        }

        private long createdAt() {
            return createdAt;
        }
    }
}
