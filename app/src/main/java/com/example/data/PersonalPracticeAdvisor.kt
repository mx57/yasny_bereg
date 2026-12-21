package com.example.data

import com.example.data.local.EmotionalState

/**
 * Deterministic, non-medical picker that matches existing catalog practices
 * to the user's current emotional state, time of day and craving level.
 *
 * Every suggested id and title is resolved through the real offline catalogs:
 * [MethodsAndScienceCatalog.therapyTechniques] and [AdditionalPracticeContent.practices].
 * No new practices are invented. Suggestions are honest support hints only:
 * they never promise a treatment effect and never replace professional help.
 */
object PersonalPracticeAdvisor {

    /** A single recommended catalog practice with a short, honest reason. */
    data class SuggestedPractice(
        val id: String,        // existing practice id from the catalogs
        val title: String,
        val reason: String     // why it fits now, one short Russian sentence
    )

    private enum class TimeBucket { NIGHT, MORNING, DAY, EVENING }

    private enum class MoodNeed { BREATHING, GROUNDING, CONNECTION, WRITING, REST, MAINTENANCE, URGE }

    private class Candidate(
        val id: String,
        val essence: String,   // short honest phrase, starts with "помогает ..."
        val timeTags: Set<TimeBucket> = emptySet(),
        val moodTags: Set<MoodNeed> = emptySet(),
        val nightRelaxation: Boolean = false
    )

    private class Ranked(
        val index: Int,
        val candidate: Candidate,
        val timeMatched: Boolean,
        val moodMatched: Boolean,
        val riskMood: Boolean,
        val score: Int
    )

    /** Risk-weighted diary states: their emotional need outranks plain time fit. */
    private val RISK_EMOTIONS = setOf(
        EmotionalState.CRISIS,
        EmotionalState.ANXIOUS,
        EmotionalState.LONELY,
        EmotionalState.TIRED
    )

    /** The only urge-surfing style practice in the catalogs («переждите пик тяги»). */
    private const val URGENT_URGE_SURFING_ID = "practice_extra_urge_surf_20"

    private val candidates: List<Candidate> = listOf(
        // Night relaxation and sleep family; also leads the list for hours 0..5.
        Candidate(
            "practice_extra_sleep_winddown_choice",
            "помогает мягко завершить день и настроиться на отдых",
            setOf(TimeBucket.NIGHT), setOf(MoodNeed.REST), nightRelaxation = true
        ),
        Candidate(
            "practice_sleep_winddown",
            "помогает спокойно закрыть день без обещаний быстро заснуть",
            setOf(TimeBucket.NIGHT, TimeBucket.EVENING), setOf(MoodNeed.REST, MoodNeed.MAINTENANCE),
            nightRelaxation = true
        ),
        Candidate(
            "practice_extra_body_scan_5min",
            "помогает заметить, где именно живёт напряжение",
            moodTags = setOf(MoodNeed.GROUNDING, MoodNeed.REST),
            nightRelaxation = true
        ),
        Candidate(
            "practice_extra_quiet_activity",
            "помогает заняться спокойным делом без отслеживания результата",
            setOf(TimeBucket.NIGHT, TimeBucket.EVENING), setOf(MoodNeed.REST),
            nightRelaxation = true
        ),
        Candidate(
            "practice_extra_grounding_objects",
            "помогает мягко вернуть внимание к безопасному окружению",
            moodTags = setOf(MoodNeed.GROUNDING),
            nightRelaxation = true
        ),
        Candidate(
            "practice_extra_breathing_choice",
            "помогает проверить, комфортно ли сейчас обратить внимание на дыхание",
            moodTags = setOf(MoodNeed.BREATHING),
            nightRelaxation = true
        ),
        Candidate(
            "practice_extra_gentle_pause",
            "помогает коротко остановиться и выбрать следующий шаг",
            moodTags = setOf(MoodNeed.BREATHING, MoodNeed.GROUNDING),
            nightRelaxation = true
        ),

        // Morning energy, breathing and rhythm (6..11).
        Candidate(
            "practice_breath_easy",
            "помогает мягко замедлить дыхание без специальных техник",
            setOf(TimeBucket.MORNING), setOf(MoodNeed.BREATHING)
        ),
        Candidate(
            "practice_extra_daily_three_anchors",
            "помогает стабилизировать минимальный распорядок дня",
            setOf(TimeBucket.MORNING)
        ),
        Candidate(
            "practice_extra_water_first",
            "помогает дать телу паузу перед первым импульсом",
            setOf(TimeBucket.MORNING), setOf(MoodNeed.URGE)
        ),
        Candidate(
            "practice_extra_one_next_step",
            "помогает сузить большую задачу до одного доступного шага",
            setOf(TimeBucket.MORNING)
        ),
        Candidate(
            "practice_meal_check",
            "помогает проверить базовые потребности: еду, отдых и сон",
            setOf(TimeBucket.MORNING), setOf(MoodNeed.REST)
        ),
        Candidate(
            "practice_pause_decision",
            "помогает создать короткую паузу перед решением",
            setOf(TimeBucket.MORNING), setOf(MoodNeed.URGE)
        ),

        // Day focus and awareness (12..17); self-regulation entries are
        // rhythm-agnostic and serve any bucket through their mood tags.
        Candidate(
            "practice_trigger_map",
            "помогает записать цепочку событий без самокритики",
            setOf(TimeBucket.DAY)
        ),
        Candidate(
            "practice_thought_record",
            "помогает разделить факт, предположение и вывод",
            moodTags = setOf(MoodNeed.WRITING)
        ),
        Candidate(
            "practice_extra_fact_or_guess",
            "помогает отделить то, что точно произошло, от догадки",
            setOf(TimeBucket.DAY)
        ),
        Candidate(
            "practice_extra_emotion_name",
            "помогает назвать чувство, не превращая его в оценку личности",
            setOf(TimeBucket.DAY)
        ),
        Candidate(
            "practice_extra_what_i_control",
            "помогает разделить свои действия и поведение окружающих",
            setOf(TimeBucket.DAY)
        ),
        Candidate(
            "practice_extra_urge_log",
            "помогает собрать наблюдения о желании без обещаний, что оно исчезнет",
            setOf(TimeBucket.DAY), setOf(MoodNeed.URGE)
        ),
        Candidate(
            "practice_extra_halt_check",
            "помогает отличить тягу от голода, злости, одиночества или усталости",
            setOf(TimeBucket.DAY), setOf(MoodNeed.REST, MoodNeed.URGE)
        ),
        Candidate(
            "practice_extra_walk_meeting_plan",
            "помогает занять рискованный час прогулкой или другим делом",
            setOf(TimeBucket.DAY, TimeBucket.EVENING), setOf(MoodNeed.URGE)
        ),

        // Evening calming and closing the day (18..23).
        Candidate(
            "practice_extra_mindful_tea",
            "помогает построить новый вечерний ритм без телефона и спешки",
            setOf(TimeBucket.EVENING)
        ),
        Candidate(
            "practice_extra_gratitude_three",
            "помогает заметить опоры дня, включая собственные шаги",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_evening_inventory",
            "помогает снизить утреннюю нагрузку заранее",
            setOf(TimeBucket.EVENING)
        ),
        Candidate(
            "practice_extra_next_day_preparation",
            "помогает подготовить одну вещь на завтра",
            setOf(TimeBucket.EVENING)
        ),
        Candidate(
            "practice_evening_routine",
            "помогает заранее выбрать спокойный вариант вечера",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_evening_two_options",
            "помогает подготовить запасной план на вечер",
            setOf(TimeBucket.EVENING)
        ),
        Candidate(
            "practice_extra_unfollow_15",
            "помогает убрать контент, который незаметно подпитывает тягу",
            setOf(TimeBucket.EVENING)
        ),
        Candidate(
            "practice_extra_end_of_day_fact",
            "помогает завершить день наблюдением, а не оценкой себя",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),

        // Connection and writing support.
        Candidate(
            "practice_support_contact",
            "помогает попросить о поддержке коротким сообщением",
            setOf(TimeBucket.DAY, TimeBucket.EVENING), setOf(MoodNeed.CONNECTION)
        ),
        Candidate(
            "practice_extra_two_contacts",
            "помогает подготовить двух людей или служб для связи",
            setOf(TimeBucket.DAY), setOf(MoodNeed.CONNECTION)
        ),
        Candidate(
            "practice_extra_message_draft",
            "помогает подготовить сообщение, которое можно отправить без раздумий",
            moodTags = setOf(MoodNeed.CONNECTION, MoodNeed.WRITING)
        ),
        Candidate(
            "practice_extra_close_with_contact",
            "помогает выбрать контакт, которому можно сообщить о состоянии",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.CONNECTION)
        ),
        Candidate(
            "practice_extra_support_ping_ritual",
            "помогает сделать связь регулярной, а не только в кризис",
            setOf(TimeBucket.MORNING), setOf(MoodNeed.CONNECTION)
        ),
        Candidate(
            "practice_social_option",
            "помогает сравнить форматы поддержки и выбрать подходящий",
            setOf(TimeBucket.DAY), setOf(MoodNeed.CONNECTION)
        ),
        Candidate(
            "practice_extra_trigger_without_blame",
            "помогает описать трудный момент нейтрально, без самокритики",
            setOf(TimeBucket.DAY), setOf(MoodNeed.WRITING)
        ),

        // Maintenance and consolidation of a stable state.
        Candidate(
            "practice_week_review",
            "помогает собрать наблюдения недели без самокритики",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_one_week_review",
            "помогает отметить ресурсы, которые уже сработали",
            setOf(TimeBucket.DAY), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_week_win_review",
            "помогает собрать то, что стоит продолжать",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_values",
            "помогает связать ближайшие шаги с тем, что для вас важно",
            setOf(TimeBucket.DAY), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_values_three",
            "помогает связать действия недели с личными ценностями",
            setOf(TimeBucket.DAY), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_milestone_reward",
            "помогает отметить прогресс делом, важным лично вам",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),
        Candidate(
            "practice_extra_future_letter",
            "помогает укрепить связь с собственной мотивацией",
            setOf(TimeBucket.EVENING), setOf(MoodNeed.MAINTENANCE)
        ),

        // Urge observation and waiting out a peak.
        Candidate(
            "practice_urge_observe",
            "помогает заметить желание без борьбы с ним",
            moodTags = setOf(MoodNeed.URGE)
        ),
        Candidate(
            "practice_extra_urge_surf_20",
            "помогает переждать пик тяги, наблюдая за ним, а не борясь",
            moodTags = setOf(MoodNeed.URGE)
        ),
        Candidate(
            "practice_extra_urge_scale_log",
            "помогает увидеть колебания тяги по вашей шкале",
            setOf(TimeBucket.DAY), setOf(MoodNeed.URGE)
        )
    )

    /** All catalog practices by id; suggestions only ever resolve through this map. */
    private val catalogById: Map<String, TherapyTechnique> by lazy {
        (MethodsAndScienceCatalog.therapyTechniques + AdditionalPracticeContent.practices)
            .associateBy { it.id }
    }

    /**
     * Builds 2–4 practice suggestions, best first. Fully deterministic:
     * the result depends only on the arguments, without randomness or hidden state.
     *
     * @param emotion current diary emotional state
     * @param hourOfDay hour of day, 0..23 (values outside the range are coerced)
     * @param cravingLevel self-reported craving 0..10; -1 (or any negative) means unknown
     */
    fun suggest(
        emotion: com.example.data.local.EmotionalState,
        hourOfDay: Int,
        cravingLevel: Int
    ): List<SuggestedPractice> {
        val bucket = bucketFor(hourOfDay)
        val moodNeeds = moodNeedsFor(emotion)
        val urgentCraving = cravingLevel >= 7

        val picked = mutableListOf<Pair<Candidate, String>>()

        // Rule 1: with a strong craving, the urge-surfing style practice comes first.
        if (urgentCraving) {
            candidateById(URGENT_URGE_SURFING_ID)?.let { candidate ->
                picked += candidate to "При сильной тяге ${timeWord(bucket)} ${candidate.essence}."
            }
        }

        // Rule 2: rank the candidates that belong to this part of the day (or are
        // rhythm-agnostic) by time fit and emotional need; for risk states the
        // emotional need outranks plain time fit on equal scores.
        val isRiskEmotion = emotion in RISK_EMOTIONS
        val ranked = candidates
            .mapIndexed { index, candidate ->
                val timeMatched = bucket in candidate.timeTags
                val moodMatched = candidate.moodTags.any { it in moodNeeds }
                val score = (if (timeMatched) 3 else 0) + (if (moodMatched) 3 else 0)
                Ranked(
                    index = index,
                    candidate = candidate,
                    timeMatched = timeMatched,
                    moodMatched = moodMatched,
                    riskMood = moodMatched && isRiskEmotion,
                    score = score
                )
            }
            .filter {
                (it.timeMatched || it.candidate.timeTags.isEmpty()) &&
                    it.score > 0 &&
                    !(urgentCraving && it.candidate.id == URGENT_URGE_SURFING_ID)
            }
            .sortedWith(
                compareByDescending<Ranked> { it.score }
                    .thenByDescending { it.riskMood }
                    .thenByDescending { it.timeMatched }
                    .thenBy { it.index }
            )

        // Rule 3: at night, a relaxation or sleep practice always leads the list.
        val ordered = if (bucket == TimeBucket.NIGHT) {
            val firstCalm = ranked.firstOrNull { it.candidate.nightRelaxation }
            if (firstCalm == null) {
                ranked
            } else {
                listOf(firstCalm) + ranked.filter { it !== firstCalm }
            }
        } else {
            ranked
        }

        val targetCount = if (urgentCraving) 4 else 3
        for (item in ordered) {
            if (picked.size >= targetCount) break
            if (picked.any { it.first.id == item.candidate.id }) continue
            picked += item.candidate to buildReason(
                essence = item.candidate.essence,
                bucket = bucket,
                timeMatched = item.timeMatched,
                moodMatched = item.moodMatched,
                emotion = emotion
            )
        }

        // Resolve real ids and titles through the catalogs; unknown ids are skipped.
        var suggestions = picked.mapNotNull { (candidate, reason) ->
            catalogById[candidate.id]?.let { practice ->
                SuggestedPractice(candidate.id, practice.title, reason)
            }
        }

        // Defensive fallback: the bucket is never returned with fewer than two items.
        if (suggestions.size < 2) {
            val usedIds = suggestions.map { it.id }.toMutableSet()
            for (candidate in candidates) {
                if (suggestions.size >= 2) break
                if (candidate.id in usedIds) continue
                val practice = catalogById[candidate.id] ?: continue
                usedIds += candidate.id
                suggestions = suggestions + SuggestedPractice(
                    id = candidate.id,
                    title = practice.title,
                    reason = "Эта практика ${candidate.essence}."
                )
            }
        }
        return suggestions
    }

    private fun bucketFor(hourOfDay: Int): TimeBucket = when (hourOfDay.coerceIn(0, 23)) {
        in 0..5 -> TimeBucket.NIGHT
        in 6..11 -> TimeBucket.MORNING
        in 12..17 -> TimeBucket.DAY
        else -> TimeBucket.EVENING
    }

    private fun moodNeedsFor(emotion: EmotionalState): Set<MoodNeed> = when (emotion) {
        EmotionalState.CRISIS -> setOf(MoodNeed.BREATHING, MoodNeed.GROUNDING)
        EmotionalState.ANXIOUS -> setOf(MoodNeed.BREATHING, MoodNeed.GROUNDING)
        EmotionalState.LONELY -> setOf(MoodNeed.CONNECTION, MoodNeed.WRITING)
        EmotionalState.TIRED -> setOf(MoodNeed.REST)
        EmotionalState.CALM, EmotionalState.PROUD -> setOf(MoodNeed.MAINTENANCE)
    }

    private fun candidateById(id: String): Candidate? = candidates.firstOrNull { it.id == id }

    private fun timeWord(bucket: TimeBucket): String = when (bucket) {
        TimeBucket.NIGHT -> "в ночное время"
        TimeBucket.MORNING -> "утром"
        TimeBucket.DAY -> "днём"
        TimeBucket.EVENING -> "вечером"
    }

    private fun moodContext(emotion: EmotionalState): String = when (emotion) {
        EmotionalState.CRISIS -> "При острой тяге"
        EmotionalState.ANXIOUS -> "При тревоге"
        EmotionalState.LONELY -> "При одиночестве"
        EmotionalState.TIRED -> "При усталости"
        EmotionalState.CALM -> "В спокойном состоянии"
        EmotionalState.PROUD -> "В уверенном состоянии"
    }

    private fun buildReason(
        essence: String,
        bucket: TimeBucket,
        timeMatched: Boolean,
        moodMatched: Boolean,
        emotion: EmotionalState
    ): String {
        val time = timeWord(bucket)
        val start = when (bucket) {
            TimeBucket.NIGHT -> "В ночное время"
            TimeBucket.MORNING -> "Утром"
            TimeBucket.DAY -> "Днём"
            TimeBucket.EVENING -> "Вечером"
        }
        val mentionNight = bucket == TimeBucket.NIGHT
        return when {
            moodMatched && (timeMatched || mentionNight) -> "${moodContext(emotion)} $time $essence."
            timeMatched || mentionNight -> "$start $essence."
            moodMatched -> "${moodContext(emotion)} $essence."
            else -> "Эта практика $essence."
        }
    }
}
