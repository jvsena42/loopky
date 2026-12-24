package com.github.jvsena42.loopky.presentation.drive

import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.data.repository.DeckRepository
import com.github.jvsena42.loopky.data.repository.IdentityRepository
import com.github.jvsena42.loopky.data.repository.SrsRepository
import com.github.jvsena42.loopky.data.storage.AppPreferences
import com.github.jvsena42.loopky.domain.model.AnswerMatcher
import com.github.jvsena42.loopky.domain.model.Card
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.domain.model.SrsGrade
import com.github.jvsena42.loopky.platform.SpeakOutcome
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The study loop for someone driving: every card is read aloud, and the car's Next, Previous and
 * Play/Pause are the whole interface.
 *
 * | | Question | Answer |
 * |---|---|---|
 * | Next | hear the answer | Good |
 * | Next twice | the same | Easy |
 * | Previous | hear the question again | Again |
 * | Previous twice | the same | hear the card again |
 *
 * Three rules hold it together. **Silence never grades**: a card nobody answered stays as it was
 * and the session moves on. **Pause acts at once**, so it is never part of a double press. And a
 * press aimed at the question must not grade the answer that has just replaced it, which is what
 * [ANSWER_GUARD] is for.
 *
 * Not a ViewModel: a car has no screen of ours to own one, so the media service holds it and
 * supplies [scope]. **Every public function must be called on that scope's single thread.**
 * Reviews go through [writeScope], which outlives the service, so a grade given as the car is
 * switched off is still saved.
 *
 * A deck studied both ways is asked forwards only, and typed answers are ignored.
 */
@Suppress("LongParameterList", "TooManyFunctions")
class DriveStudySession(
    private val scope: CoroutineScope,
    private val writeScope: CoroutineScope,
    private val identityRepository: IdentityRepository,
    private val deckRepository: DeckRepository,
    private val srsRepository: SrsRepository,
    private val appPreferences: AppPreferences,
    private val voice: DriveVoice,
    private val script: DriveScript,
) {
    private val _state = MutableStateFlow(DriveState())
    val state: StateFlow<DriveState> = _state.asStateFlow()

    private var choice: DriveChoice = DriveChoice.Everything

    /** Null until loaded, and again once finished, so another Play asks what is due now. */
    private var queue: List<DriveCard>? = null
    private var index = 0

    /** Whether the current card's answer has been reached. Kept across a pause. */
    private var isAnswering = false

    /** Whose cards [queue] holds. A review must never be written into another account. */
    private var owner: String? = null

    /** Decks the phone turned out to have no voice for. */
    private val unvoicedDecks = mutableSetOf<String>()
    private var cardsRead = 0

    private var runJob: Job? = null
    private var lastWrite: Job? = null

    /** What the session is waiting on. The first [Input] to complete it wins; the rest are late. */
    private var step: CompletableDeferred<Input>? = null
    private var pendingPress: PendingPress? = null
    private var answerGuard: Job? = null

    private class DriveCard(val card: Card, val deck: Deck) {
        val question = Line(card.front.text.spoken(), requireNotNull(deck.frontLang))
        val answer = Line(card.back.text.spoken(), requireNotNull(deck.backLang))
    }

    private data class Line(val text: String, val languageTag: String)

    private sealed interface Input {
        /** The wait ran out with no press. */
        data object Silence : Input
        data object Advance : Input
        data object Repeat : Input
        data class Grade(val grade: SrsGrade) : Input
        data class Unvoiced(val outcome: SpeakOutcome) : Input
    }

    private enum class Button { Next, Previous }

    private class PendingPress(val button: Button, val job: Job)

    /** Choose what to play. Keeps playing if it was, and otherwise waits for [play]. */
    fun select(choice: DriveChoice) {
        stopRun()
        this.choice = choice
        queue = null
        _state.update { DriveState(isPlaying = it.isPlaying) }
        if (_state.value.isPlaying) startRun()
    }

    /** Start, or pick up where [pause] left off by reading the current side again. */
    fun play() {
        if (runJob?.isActive == true) return
        _state.update { it.copy(isPlaying = true) }
        startRun()
    }

    fun pause() {
        stopRun()
        _state.update {
            it.copy(isPlaying = false, mode = if (it.mode == DriveMode.Loading) DriveMode.Idle else it.mode)
        }
    }

    /** A press while paused only resumes: the driver may not remember which card it was on. */
    fun next() {
        if (!_state.value.isPlaying) return play()
        when (_state.value.mode) {
            DriveMode.Tutorial, DriveMode.Question -> step?.complete(Input.Advance)
            DriveMode.Answer -> if (answerGuard?.isActive != true) pressForGrade(Button.Next)
            else -> Unit
        }
    }

    fun previous() {
        if (!_state.value.isPlaying) return play()
        when (_state.value.mode) {
            DriveMode.Tutorial, DriveMode.Question -> step?.complete(Input.Repeat)
            DriveMode.Answer ->
                if (answerGuard?.isActive == true) {
                    step?.complete(Input.Repeat)
                } else {
                    pressForGrade(Button.Previous)
                }
            else -> Unit
        }
    }

    /** A grade from an on-screen button, which needs no double-press wait. */
    fun grade(grade: SrsGrade) {
        if (_state.value.isPlaying && _state.value.mode == DriveMode.Answer) settle(Input.Grade(grade))
    }

    /** End the session and send what was graded. The instance is not usable afterwards. */
    fun close() {
        pause()
        flushAfterWrites()
    }

    // ── Presses ──────────────────────────────────────────────────────────────

    private fun pressForGrade(button: Button) {
        val waiting = step ?: return
        if (pendingPress?.takeIf { it.job.isActive }?.button == button) {
            settle(if (button == Button.Next) Input.Grade(SrsGrade.Easy) else Input.Repeat)
            return
        }
        // The other button within the window is a change of mind, so it starts over.
        pendingPress?.job?.cancel()
        val job = scope.launch {
            delay(DOUBLE_PRESS_WINDOW)
            waiting.complete(Input.Grade(if (button == Button.Next) SrsGrade.Good else SrsGrade.Again))
        }
        pendingPress = PendingPress(button, job)
    }

    /** Completed before the cancel, or the silence waiting on that press could be resumed first. */
    private fun settle(input: Input) {
        step?.complete(input)
        pendingPress?.job?.cancel()
        pendingPress = null
    }

    // ── The loop ─────────────────────────────────────────────────────────────

    private fun startRun() {
        runJob?.cancel()
        runJob = scope.launch {
            runSuspendCatching { runSession() }.onFailure {
                Log.e(TAG, "run: FAILED — ${it.message}", it)
                queue = null
                _state.update { state -> state.copy(error = it.toErrorReason()) }
                stopWith(DriveMode.Failed)
            }
        }
    }

    private fun stopRun() {
        runJob?.cancel()
        runJob = null
        pendingPress?.job?.cancel()
        pendingPress = null
        answerGuard?.cancel()
        step = null
    }

    private suspend fun runSession() {
        _state.update { it.copy(error = null) }
        if (choice == DriveChoice.Tutorial) {
            readTutorial()
            _state.update { DriveState() }
            return
        }
        val pubky = identityRepository.signedIn() ?: return stopWith(DriveMode.SignedOut)
        if (pubky != owner) queue = null
        if (queue == null) prepareQueue(pubky)
        study()
    }

    /** The first session ever opens with the guide, which covers the wait for the cards. */
    private suspend fun prepareQueue(pubky: String) = coroutineScope {
        val loading = async { runSuspendCatching { loadCards() } }
        if (!appPreferences.driveTutorialHeard.first()) readTutorial()
        _state.update { DriveState(mode = DriveMode.Loading, isPlaying = true) }
        val cards = loading.await().getOrThrow()
        queue = cards
        owner = pubky
        index = 0
        cardsRead = 0
        isAnswering = false
        unvoicedDecks.clear()
        _state.update { it.copy(total = cards.size) }
    }

    private suspend fun loadCards(): List<DriveCard> {
        val cards = when (val chosen = choice) {
            is DriveChoice.SingleDeck -> srsRepository.dueForDeck(chosen.deckId)
            else -> srsRepository.dueToday()
        }
        val decks = cards.map { it.deckId }.distinct().associateWith { deckRepository.getLocal(it) }
        return cards.mapNotNull { card ->
            decks[card.deckId]
                ?.takeIf { it.speechReady && card.front.text.isSpeakable() && card.back.text.isSpeakable() }
                ?.let { DriveCard(card, it) }
        }
    }

    private suspend fun readTutorial() {
        _state.update { DriveState(mode = DriveMode.Tutorial, isPlaying = true) }
        val line = Line(script.tutorial, script.languageTag)
        do {
            val input = readAndWait(listOf(line), wait = Duration.ZERO, rate = 1f)
        } while (input == Input.Repeat)
        appPreferences.setDriveTutorialHeard(true)
    }

    private suspend fun study() {
        val cards = queue.orEmpty()
        if (cards.isEmpty()) return stopWith(DriveMode.NothingDue)
        while (index < cards.size) {
            val current = cards[index]
            if (currentPubky() != owner) {
                queue = null
                return stopWith(DriveMode.SignedOut)
            }
            val outcome = if (current.deck.id in unvoicedDecks) null else readCard(current)
            if (outcome == SpeakOutcome.EngineUnavailable) return stopWith(DriveMode.VoiceMissing)
            if (outcome == SpeakOutcome.LanguageUnavailable) unvoicedDecks += current.deck.id
            if (outcome == SpeakOutcome.Spoken) cardsRead++
            index++
            isAnswering = false
        }
        queue = null
        flushAfterWrites()
        if (cardsRead == 0) return stopWith(DriveMode.VoiceMissing)
        _state.update { it.copy(mode = DriveMode.Finished) }
        sayOwn(script.finished(_state.value.reviewed))
        _state.update { it.copy(isPlaying = false) }
    }

    /** One card from wherever a pause left it to its grade, or to silence. */
    private suspend fun readCard(current: DriveCard): SpeakOutcome {
        val rate = appPreferences.listenSpeed.first()
        if (!isAnswering) {
            show(DriveMode.Question, current)
            var input: Input
            do {
                input = readAndWait(listOf(current.question), THINKING_TIME, rate)
            } while (input == Input.Repeat)
            if (input is Input.Unvoiced) return input.outcome
            isAnswering = true
            answerGuard = scope.launch { delay(ANSWER_GUARD) }
        }
        show(DriveMode.Answer, current)
        var lines = listOf(current.answer)
        while (true) {
            when (val input = readAndWait(lines, GRADING_TIME, rate)) {
                Input.Repeat -> lines = listOf(current.question, current.answer)
                is Input.Unvoiced -> return input.outcome
                is Input.Grade -> {
                    record(current.card, input.grade)
                    sayOwn(script.gradeNames.getValue(input.grade))
                    return SpeakOutcome.Spoken
                }
                Input.Advance, Input.Silence -> return SpeakOutcome.Spoken
            }
        }
    }

    private fun show(mode: DriveMode, current: DriveCard) = _state.update {
        it.copy(mode = mode, deckTitle = current.deck.title, position = index + 1)
    }

    /** Read [lines], then wait. Any press ends it, mid-word included. */
    private suspend fun readAndWait(lines: List<Line>, wait: Duration, rate: Float): Input = coroutineScope {
        val waiting = CompletableDeferred<Input>()
        step = waiting
        val reading = launch {
            for (line in lines) {
                val outcome = voice.say(line.text, line.languageTag, rate)
                if (outcome != SpeakOutcome.Spoken) {
                    waiting.complete(Input.Unvoiced(outcome))
                    return@launch
                }
            }
            delay(wait)
            // A press made as the time ran out is still the driver's answer.
            pendingPress?.job?.join()
            waiting.complete(Input.Silence)
        }
        val input = waiting.await()
        step = null
        reading.cancel()
        input
    }

    /**
     * Counted now and written on [writeScope], one after another: every twentieth review waits for
     * the homeserver, and the next card must not wait with it.
     */
    private fun record(card: Card, grade: SrsGrade) {
        _state.update { it.copy(reviewed = it.reviewed + 1) }
        val previous = lastWrite
        val author = owner
        lastWrite = writeScope.launch {
            previous?.join()
            if (currentPubky() != author) return@launch
            runSuspendCatching { srsRepository.review(card, grade).getOrThrow() }
                .onFailure { Log.e(TAG, "record: FAILED — ${it.message}", it) }
        }
    }

    private fun flushAfterWrites() {
        val previous = lastWrite
        lastWrite = writeScope.launch {
            previous?.join()
            srsRepository.flushAsync()
        }
    }

    private suspend fun stopWith(problem: DriveMode) {
        _state.update { it.copy(mode = problem) }
        script.problems[problem]?.let { sayOwn(it) }
        _state.update { it.copy(isPlaying = false) }
    }

    private suspend fun sayOwn(text: String) {
        voice.say(text, script.languageTag)
    }

    private suspend fun currentPubky(): String? = identityRepository.currentSession()?.identity?.pubky

    internal companion object {
        private const val TAG = "Loopky/DriveSession"

        /** How long a second press may trail the first. A single grade answers this much later. */
        internal val DOUBLE_PRESS_WINDOW = 450.milliseconds
        internal val ANSWER_GUARD = 800.milliseconds
        internal val THINKING_TIME = 5.seconds
        internal val GRADING_TIME = 6.seconds

        /** Past this a side is an article, not something to hold in mind at the wheel. */
        internal const val MAX_SPOKEN_CHARS = 400
    }
}

private fun String?.spoken(): String = AnswerMatcher.stripParentheticals(orEmpty())

private fun String?.isSpeakable(): Boolean =
    AnswerMatcher.isTypable(orEmpty()) && spoken().length <= DriveStudySession.MAX_SPOKEN_CHARS
