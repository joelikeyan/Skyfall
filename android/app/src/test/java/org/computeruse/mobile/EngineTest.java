package org.computeruse.mobile;

import java.nio.file.Files;
import java.util.List;

public final class EngineTest {
    static int checks;
    @org.junit.Test public void offlineRegression() throws Exception { checks = 0; main(new String[0]); }

    @org.junit.Test public void importsWithoutOverwriting() throws Exception {
        var folder = Files.createTempDirectory("import-drafts").toFile();
        Drafts drafts = new Drafts(folder);
        try {
            String value = "A draft 🧭";
            var original = drafts.saveNew(value);
            var copy = drafts.importText(new java.io.ByteArrayInputStream(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            org.junit.Assert.assertNotEquals(original, copy);
            org.junit.Assert.assertEquals(value, drafts.read(copy));
            for (byte[] invalid : new byte[][] {new byte[0], {(byte)0xff}, new byte[64001]}) {
                org.junit.Assert.assertThrows(java.io.IOException.class, () -> drafts.importText(new java.io.ByteArrayInputStream(invalid)));
            }
            org.junit.Assert.assertEquals(2, drafts.list().length);
        } finally {
            for (var f : drafts.list()) Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(folder.toPath().resolve("drafts"));
            Files.deleteIfExists(folder.toPath());
        }
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }

    static void rejected(String text) {
        try { Engine.parse(text); }
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + text);
    }

    public static void main(String[] args) throws Exception {
        check(Engine.parse(" OPEN   CALCULATOR. ").get(0).kind == Engine.Kind.CALCULATOR);
        check(Engine.parse("Open Notepad").get(0).kind == Engine.Kind.EDITOR);
        check(Engine.parse("Draft in Notepad: $HOME & café").get(0).body.equals("$HOME & café"));
        check(Engine.parse("Show on screen: Open calculator").get(0).kind == Engine.Kind.NOTE);
        check(Engine.parse("Open my drafts\r\n\r\nLaunch Notepad").size() == 2);
        rejected("");
        rejected("Open calculator\nOpen Chrome");
        rejected("Open calculator && whoami");
        rejected("open calculator: other");
        rejected("Show on screen: ");
        rejected("Show on screen: " + "a".repeat(181));
        rejected("Open calculator\n".repeat(9));
        rejected("Draft in editor: " + "x".repeat(1201));
        check(Engine.safeVoice("open calculator.").equals("open calculator"));
        check(Engine.safeVoice("open notepad").equals("open editor"));
        check(Engine.safeVoice("run shell") == null);
        check(Engine.safeVoice("open calculator: now") == null);

        Engine.Gate gate = new Engine.Gate();
        String original = "Open Calculator\nOpen my drafts";
        gate.stage(original);
        check(gate.preview().size() == 2 && !gate.active());
        check(gate.next(original) == null);
        check(gate.preview().isEmpty());
        gate.stage(original);
        check(!gate.start("Open Editor"));
        check(gate.start(original));
        check(gate.next(original).kind == Engine.Kind.CALCULATOR);
        gate.stop();
        check(gate.next(original) == null);
        check(gate.preview().isEmpty());
        gate.stage(original);
        check(gate.start(original));
        check(gate.next("Open editor") == null);
        check(!gate.active() && gate.preview().isEmpty());
        gate.stage("Open editor");
        check(gate.start("Open editor"));
        check(gate.next("Open editor").kind == Engine.Kind.EDITOR);
        check(!gate.active());
        gate.stage(original);
        try { gate.stage("unknown"); } catch (IllegalArgumentException expected) {}
        check(gate.preview().equals(List.of()));

        var root = Files.createTempDirectory("computer-use-test").toFile();
        Drafts store = new Drafts(root);
        try {
            check(store.list().length == 0);
            var a = store.saveNew("Apple & café");
            var b = store.saveNew("Banana");
            check(!a.equals(b));
            check(store.list().length == 2);
            check(store.read(a).equals("Apple & café"));
            check(store.read(b).equals("Banana"));
            try { store.saveNew(""); throw new AssertionError("Accepted empty draft"); }
            catch (java.io.IOException expected) { checks++; }
            try { store.saveNew("🧪".repeat(16001)); throw new AssertionError("Accepted oversized draft"); }
            catch (java.io.IOException expected) { checks++; }
            check(store.list().length == 2);
        } finally {
            for (var f : store.list()) Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(root.toPath().resolve("drafts"));
            Files.deleteIfExists(root.toPath());
        }
        System.out.println("Passed " + checks + " Android-port JVM assertions.");
    }
}
