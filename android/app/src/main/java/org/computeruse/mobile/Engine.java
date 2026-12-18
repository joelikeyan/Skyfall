package org.computeruse.mobile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Engine {
    enum Kind { EDITOR, DRAFT, CALCULATOR, DRAFTS, NOTE }

    static final class Step {
        final Kind kind;
        final String label;
        final String body;

        Step(Kind kind, String label, String body) {
            this.kind = kind;
            this.label = label;
            this.body = body;
        }
    }

    static List<Step> parse(String request) {
        if (request.length() > 10000) throw new IllegalArgumentException("Request is too long.");
        List<Step> steps = new ArrayList<>();
        for (String raw : request.split("\\r?\\n")) {
            String line = raw.strip();
            if (line.isEmpty()) continue;
            if (steps.size() == 8) throw new IllegalArgumentException("Use no more than 8 actions.");
            int colon = line.indexOf(':');
            String verb = normalize(colon >= 0 ? line.substring(0, colon) : line);
            if (colon >= 0) {
                String body = line.substring(colon + 1).strip();
                boolean note = verb.equals("show on screen");
                boolean draft = verb.equals("draft in notepad") || verb.equals("draft in editor");
                if (!note && !draft) throw invalid(steps.size());
                int max = note ? 180 : 1200;
                if (body.isEmpty() || body.length() > max ||
                    body.chars().anyMatch(c -> c < 32 && c != '\t')) {
                    throw new IllegalArgumentException("Use 1–" + max + " characters after the colon.");
                }
                steps.add(new Step(note ? Kind.NOTE : Kind.DRAFT,
                    note ? "Show a temporary screen note" : "Save a new private draft and open the editor", body));
                continue;
            }
            switch (verb) {
                case "open notepad":
                case "launch notepad":
                case "open editor":
                    steps.add(new Step(Kind.EDITOR, "Open the built-in editor", ""));
                    break;
                case "open calculator":
                case "launch calculator":
                    steps.add(new Step(Kind.CALCULATOR, "Open Calculator", ""));
                    break;
                case "open my drafts":
                case "show my drafts":
                    steps.add(new Step(Kind.DRAFTS, "Open private drafts", ""));
                    break;
                default: throw invalid(steps.size());
            }
        }
        if (steps.isEmpty()) throw new IllegalArgumentException("Enter a request first.");
        return List.copyOf(steps);
    }

    static String safeVoice(String candidate) {
        String verb = normalize(candidate);
        switch (verb) {
            case "open notepad": return "open editor";
            case "open editor":
            case "open calculator":
            case "open my drafts": return verb;
            default: return null;
        }
    }

    private static String normalize(String raw) {
        return raw.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceFirst("\\.$", "");
    }

    private static IllegalArgumentException invalid(int completed) {
        return new IllegalArgumentException("Line " + (completed + 1) + " isn't supported. Nothing queued.");
    }

    static final class Gate {
        private final ArrayDeque<Step> pending = new ArrayDeque<>();
        private String text;
        private boolean running;

        void stage(String request) {
            stop();
            pending.addAll(parse(request));
            text = request;
        }

        boolean start(String request) {
            if (running || pending.isEmpty() || !matches(request)) return false;
            running = true;
            return true;
        }

        Step next(String request) {
            if (!running || !matches(request)) {
                stop();
                return null;
            }
            Step result = pending.pollFirst();
            if (pending.isEmpty()) stop();
            return result;
        }

        void stop() {
            pending.clear();
            text = null;
            running = false;
        }

        private boolean matches(String request) {
            return text != null && text.equals(request);
        }

        boolean active() { return running; }
        List<Step> preview() { return List.copyOf(pending); }
    }
}
