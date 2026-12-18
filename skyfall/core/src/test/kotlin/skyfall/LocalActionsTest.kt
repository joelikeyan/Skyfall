package skyfall

import org.junit.Assert.*
import org.junit.Test

class LocalActionsTest {
    private fun parse(s: String) = LocalActions.parse(s, setOf("back", "ctrl+f", "enter"))

    @Test
    fun naturalPhrasesSupportPolitenessAndMultipleActions() {
        val cases =
            mapOf(
                "OK Skyfall, please show me some sample ink." to LocalAction.DEMO,
                "Get rid of all those arrows on my screen!" to LocalAction.CLEAR,
                "Could you tell me what time it is?" to LocalAction.TIME,
                "What's today's date?" to LocalAction.DATE,
                "What mode am I in?" to LocalAction.STATUS,
                "What can you do offline?" to LocalAction.HELP,
                "Never mind!" to LocalAction.STOP,
                "@ff stop" to LocalAction.STOP,
            )
        for ((task, action) in cases) assertEquals(
            task,
            Command.Local(LocalPlan(listOf(action))),
            parse(task),
        )
        val result =
            parse("Tell me the date and time then draw an underline near the bottom")
                as Command.Local
        assertEquals(listOf(LocalAction.DATE, LocalAction.TIME), result.plan.actions)
        assertEquals(listOf(Mark("underline", 390, 850, 610, 850)), result.plan.marks)
        assertEquals(
            Command.Input(Step("move", 250, 900)),
            parse("Position the cursor at 25%, 90%"),
        )
        assertEquals(Command.Input(Step("key", value = "ctrl+f")), parse("Hit control F"))
    }

    @Test
    fun customOfflineInkPreservesQuotedTextAndArrowEndpoints() {
        val note = parse("Add a label saying “Start and Stop” in the top left") as Command.Local
        assertEquals(Mark("label", 150, 150, text = "Start and Stop"), note.plan.marks.single())
        val arrow = parse("Draw an arrow from the lower right to the middle") as Command.Local
        assertEquals(Mark("arrow", 850, 850, 500, 500), arrow.plan.marks.single())
    }

    @Test
    fun refusesPartialMatchesAndUnsafeDirectInput() {
        for (text in
            listOf(
                "Don't scroll down",
                "What if I click Save?",
                "How do I clear the ink?",
                "What time is it in Madrid?",
                "Scroll down and delete this",
                "Please stop the music",
                "Point to the submit button",
                "Type “one” then press Enter",
                "Tell me the date and email it",
            )) {
            assertNull(text, parse(text))
        }
        for (text in
            listOf(
                "Type “one\ntwo”",
                "Type “a\u202eb”",
                "Type “${"x".repeat(301)}”",
                "Press Tab",
                "Move the mouse to 120%, 1%",
                "Show the ink demo and stop",
            )) {
            assertTrue(text, parse(text) is Command.Clarify)
        }
        assertEquals(
            Command.Input(Step("type", value = "Stop and press Enter!")),
            parse("Please type “Stop and press Enter!”"),
        )
    }

    @Test
    fun dictationPreservesTheWholeRemainderWithoutRunningIt() {
        assertEquals(
            Command.Input(Step("type", value = "Hello and send now!")),
            parse("Could you type the words Hello and send now!"),
        )
        assertEquals(
            Command.Input(Step("type", value = "hello there")),
            parse("Type the words hello there"),
        )
        assertTrue(parse("Type the text one\ntwo") is Command.Clarify)
    }

    @Test
    fun consequencesDetermineConfirmationInsteadOfGestureOrPayload() {
        for (control in
            listOf(
                "Send",
                "Buy now",
                "Pay $25",
                "Confirm purchase",
                "Delete permanently",
                "Empty Recycle Bin",
                "Discard changes",
                "Publish",
                "Submit",
            )) {
            assertTrue(
                control,
                Step("tap", control = control).needsConfirmation("Activate the button"),
            )
            assertTrue(
                control,
                Step("key", value = "enter", control = control).needsConfirmation("Press Enter"),
            )
        }
        for (control in
            listOf(
                "Review order",
                "Compose",
                "Move to Trash",
                "Save draft",
                "Search",
                "Senders",
                "Post options",
                "Purchase history",
                "Send settings",
            )) {
            assertFalse(control, Step("tap", control = control).needsConfirmation("Open the view"))
        }
        assertFalse(Step("type", value = "Buy now").needsConfirmation("Type the message"))
        assertTrue(
            Step("type", value = "A", impact = Impact.IRREVERSIBLE).needsConfirmation("Auto-submit")
        )
        assertTrue(
            Step("key", value = "back", impact = Impact.IRREVERSIBLE).needsConfirmation("Discard")
        )
        assertFalse(Step("move", control = "Send").needsConfirmation("Send"))
        assertFalse(Step("scroll", control = "Send").needsConfirmation("Send"))
    }
}
