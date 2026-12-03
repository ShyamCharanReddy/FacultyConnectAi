package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.UnitQuizGenerationResult
import com.facultyconnect.ai.domain.model.UnitQuizMode
import com.facultyconnect.ai.domain.model.UnitQuizQuestion
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.serialization.json.Json
import javax.inject.Inject

class GenerateUnitQuizUseCase @Inject constructor(
    private val lectureRepository: LectureRepository,
    private val studyMaterialRepository: StudyMaterialRepository,
    private val aiRepository: AiRepository,
    private val queryLogRepository: QueryLogRepository
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend operator fun invoke(
        subjectCode: String,
        folderCategory: FolderCategory,
        mode: UnitQuizMode = UnitQuizMode.QUICK_CHECK
    ): Result<UnitQuizGenerationResult> = runSuspendCatching {
        val cleanSubject = subjectCode.trim().uppercase()
        val unitMaterials = studyMaterialRepository.getMaterialsBySubjectAndFolder(
            cleanSubject,
            folderCategory
        )
        val unitChunks = lectureRepository.getLectureChunks(cleanSubject)
            .filter { chunk ->
                chunk.lectureTitle.startsWith(folderCategory.displayName, ignoreCase = true)
            }
        val weakTopics = if (mode == UnitQuizMode.RETEST_WEAK_TOPICS) {
            collectWeakTopics(cleanSubject, folderCategory)
        } else {
            emptyList()
        }

        val combinedNotes = buildString {
            unitChunks.forEach { chunk ->
                appendLine("[Chunk: ${chunk.lectureTitle}]")
                appendLine(chunk.content)
                appendLine()
            }
            if (isBlank()) {
                unitMaterials.forEach { material ->
                    appendLine("[Material: ${material.title} (${material.fileName})]")
                    appendLine(material.contentBody)
                    appendLine()
                }
            }
        }.trim().take(4_500)

        if (aiRepository.isApiKeyConfigured && combinedNotes.isNotBlank()) {
            val aiResult = aiRepository.generateUnitQuizJson(
                systemPrompt = QUIZ_SYSTEM_PROMPT,
                quizPrompt = buildQuizPrompt(cleanSubject, folderCategory, combinedNotes, mode, weakTopics)
            ).getOrNull()

            if (aiResult != null && aiResult.isFromRemoteModel && aiResult.text.isNotBlank()) {
                val parsed = parseQuizJson(aiResult.text)
                if (parsed.size >= 5) {
                    return@runSuspendCatching UnitQuizGenerationResult(
                        subjectCode = cleanSubject,
                        folderCategory = folderCategory,
                        questions = parsed.take(5),
                        isFromRemoteModel = true,
                        mode = mode,
                        weakTopicCount = weakTopics.size
                    )
                }
            }
        }

        UnitQuizGenerationResult(
            subjectCode = cleanSubject,
            folderCategory = folderCategory,
            questions = buildDeterministicUnitQuiz(cleanSubject, folderCategory, combinedNotes, mode, weakTopics),
            isFromRemoteModel = false,
            mode = mode,
            weakTopicCount = weakTopics.size
        )
    }

    private suspend fun collectWeakTopics(
        subjectCode: String,
        folderCategory: FolderCategory
    ): List<String> {
        val missPrefix = "[Quiz Miss - ${folderCategory.displayName}]"
        return queryLogRepository.getLogsBySubject(subjectCode)
            .mapNotNull { log ->
                val text = log.queryText.trim()
                when {
                    text.startsWith(missPrefix, ignoreCase = true) -> {
                        text.removeRange(0, missPrefix.length)
                            .trim()
                            .substringBefore(':')
                            .trim()
                            .ifBlank { text }
                    }
                    log.similarityScore < 0.75f &&
                        !text.startsWith("[Quiz Miss", ignoreCase = true) &&
                        (log.matchedLectureTitle == null ||
                            log.matchedLectureTitle.startsWith(folderCategory.displayName, ignoreCase = true)) -> {
                        text.take(70)
                    }
                    else -> null
                }
            }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(8)
    }

    suspend fun recordQuizMiss(
        subjectCode: String,
        studentName: String,
        folderCategory: FolderCategory,
        question: UnitQuizQuestion
    ) {
        queryLogRepository.logQuery(
            subjectCode = subjectCode.trim().uppercase(),
            studentName = studentName.ifBlank { "Student" },
            queryText = "[Quiz Miss - ${folderCategory.displayName}] ${question.concept}: ${question.question}",
            matchedLectureTitle = "${folderCategory.displayName} • AI Practice Quiz",
            similarityScore = 0.0f,
            isQuestionSubmission = false
        )
    }

    internal fun parseQuizJson(rawText: String): List<UnitQuizQuestion> {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val startIdx = cleaned.indexOf('[')
        val endIdx = cleaned.lastIndexOf(']')
        if (startIdx == -1 || endIdx <= startIdx) return emptyList()
        val arraySlice = cleaned.substring(startIdx, endIdx + 1)

        return runCatching {
            jsonParser.decodeFromString<List<UnitQuizQuestion>>(arraySlice)
                .filter { q ->
                    q.question.isNotBlank() &&
                        q.options.size == 4 &&
                        q.correctOptionIndex in 0..3
                }
                .mapIndexed { idx, q ->
                    q.copy(
                        id = q.id.ifBlank { "quiz-q-${idx + 1}" },
                        concept = q.concept.ifBlank { "Core Unit Concept" },
                        explanation = q.explanation.ifBlank {
                            "Review ${q.concept.ifBlank { "this unit" }} in the lecture notes."
                        }
                    )
                }
        }.getOrElse { emptyList() }
    }

    private fun buildDeterministicUnitQuiz(
        subjectCode: String,
        folderCategory: FolderCategory,
        notes: String,
        mode: UnitQuizMode,
        weakTopics: List<String>
    ): List<UnitQuizQuestion> {
        val lower = notes.lowercase()
        val unitLabel = "${subjectCode} ${folderCategory.displayName}"
        val baseQuestions = when {
            "big-o" in lower || "asymptotic" in lower -> listOf(
                UnitQuizQuestion(
                    id = "offline-q1",
                    question = "In Big-O notation, what happens to constant factors and lower-order terms in 3n^2 + 4n + 10?",
                    options = listOf(
                        "They are dropped, leaving O(n^2)",
                        "Only 10 is dropped, leaving O(3n^2 + 4n)",
                        "They stay as O(3n^2)",
                        "It simplifies to O(n log n)"
                    ),
                    correctOptionIndex = 0,
                    explanation = "As input size n grows arbitrarily large, lower-order terms and constant multipliers are absorbed into c in f(n) <= c * g(n).",
                    concept = "Asymptotic Simplification"
                ),
                UnitQuizQuestion(
                    id = "offline-q2",
                    question = "Which time complexity best describes binary search on a sorted array?",
                    options = listOf("O(1)", "O(log n)", "O(n)", "O(n^2)"),
                    correctOptionIndex = 1,
                    explanation = "Binary search halves the remaining search interval on every comparison, yielding O(log n) steps.",
                    concept = "Logarithmic Complexity"
                ),
                UnitQuizQuestion(
                    id = "offline-q3",
                    question = "In f(n) = O(g(n)), what must hold for positive constants c and n0?",
                    options = listOf(
                        "f(n) >= c * g(n) for all n >= n0",
                        "f(n) == g(n) for n = 0",
                        "f(n) <= c * g(n) for all n >= n0",
                        "f(n) / g(n) -> infinity"
                    ),
                    correctOptionIndex = 2,
                    explanation = "Big-O defines an asymptotic upper bound: f(n) <= c * g(n) for all n >= n0.",
                    concept = "Formal Big-O Definition"
                ),
                UnitQuizQuestion(
                    id = "offline-q4",
                    question = "Which complexity class typically corresponds to merge sort?",
                    options = listOf("O(n)", "O(n log n)", "O(log n)", "O(2^n)"),
                    correctOptionIndex = 1,
                    explanation = "Merge sort divides the array in log n levels and performs O(n) merging work per level.",
                    concept = "Common Complexity Classes"
                ),
                UnitQuizQuestion(
                    id = "offline-q5",
                    question = "Direct indexing into an array by index i runs in what time?",
                    options = listOf("O(1)", "O(log n)", "O(n)", "O(n log n)"),
                    correctOptionIndex = 0,
                    explanation = "Random access via base_address + i * element_size takes constant O(1) time.",
                    concept = "Constant Time Access"
                )
            )
            "avl" in lower || "bst" in lower || "tree" in lower -> listOf(
                UnitQuizQuestion(
                    id = "offline-q1",
                    question = "What causes an unbalanced Binary Search Tree (BST) to degrade to O(n) operations?",
                    options = listOf(
                        "Inserting elements in strictly sorted order",
                        "Having duplicate leaf heights",
                        "Balancing with LL rotations",
                        "Using post-order traversal"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Sorted insertions create a skewed linked-list-like chain of height O(n).",
                    concept = "Skewed BST Degeneration"
                ),
                UnitQuizQuestion(
                    id = "offline-q2",
                    question = "Which set of balance factors is valid for every node in an AVL tree?",
                    options = listOf("{0, 1, 2}", "{-1, 0, +1}", "{-2, -1, 0}", "{0} only"),
                    correctOptionIndex = 1,
                    explanation = "An AVL tree enforces |leftHeight - rightHeight| <= 1, keeping balance factors in {-1, 0, +1}.",
                    concept = "AVL Balance Factor"
                ),
                UnitQuizQuestion(
                    id = "offline-q3",
                    question = "Which AVL rotation fixes a left child's right-heavy imbalance (balance factor +2, left child -1)?",
                    options = listOf("LL single rotation", "RR single rotation", "LR double rotation", "Leaf swap"),
                    correctOptionIndex = 2,
                    explanation = "A Left-Right (LR) imbalance requires rotating the left child left, then rotating the unbalanced node right.",
                    concept = "LR Double Rotation"
                ),
                UnitQuizQuestion(
                    id = "offline-q4",
                    question = "What invariant does every BST node satisfy?",
                    options = listOf(
                        "Left subtree keys < node key < right subtree keys",
                        "Parent key is always greater than both children",
                        "Tree is always complete",
                        "Balance factor is always 0"
                    ),
                    correctOptionIndex = 0,
                    explanation = "BST ordering puts strictly smaller keys in the left subtree and larger keys in the right subtree.",
                    concept = "BST Ordering Invariant"
                ),
                UnitQuizQuestion(
                    id = "offline-q5",
                    question = "What is the worst-case search time complexity in a height-balanced AVL tree?",
                    options = listOf("O(1)", "O(log n)", "O(n)", "O(n log n)"),
                    correctOptionIndex = 1,
                    explanation = "Maintaining balance guarantees tree height stays O(log n), bounding search, insert, and delete.",
                    concept = "Balanced Tree Complexity"
                )
            )
            "memoization" in lower || "tabulation" in lower || "dynamic programming" in lower -> listOf(
                UnitQuizQuestion(
                    id = "offline-q1",
                    question = "Which two properties characterize problems solvable by Dynamic Programming?",
                    options = listOf(
                        "Greedy choice and randomized hashing",
                        "Optimal substructure and overlapping subproblems",
                        "Sorted input and constant space",
                        "Divide-and-conquer and disjoint recursion"
                    ),
                    correctOptionIndex = 1,
                    explanation = "DP relies on combining optimal subproblem solutions (optimal substructure) and reusing repeated states (overlapping subproblems).",
                    concept = "DP Core Properties"
                ),
                UnitQuizQuestion(
                    id = "offline-q2",
                    question = "What is the main advantage of bottom-up tabulation over top-down memoization?",
                    options = listOf(
                        "Avoids recursion call-stack overflow and call overhead",
                        "Always explores fewer states on sparse inputs",
                        "Does not require a table or array",
                        "Works without base cases"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Tabulation fills the DP array iteratively from base cases upward, avoiding deep call stacks.",
                    concept = "Tabulation vs Memoization"
                ),
                UnitQuizQuestion(
                    id = "offline-q3",
                    question = "How does top-down memoization avoid redundant recursive work?",
                    options = listOf(
                        "By sorting recursion trees alphabetically",
                        "By caching computed subproblem results in a map or array",
                        "By discarding base cases",
                        "By running DFS twice"
                    ),
                    correctOptionIndex = 1,
                    explanation = "Each solved state is stored in a cache and returned in O(1) on subsequent visits.",
                    concept = "Memoization Caching"
                ),
                UnitQuizQuestion(
                    id = "offline-q4",
                    question = "Which classic problem demonstrates DP table reuse in this unit?",
                    options = listOf("Binary Search", "0/1 Knapsack", "Array indexing", "Linear Scan"),
                    correctOptionIndex = 1,
                    explanation = "0/1 Knapsack combines optimal substructure over item prefixes and capacity budgets.",
                    concept = "0/1 Knapsack DP"
                ),
                UnitQuizQuestion(
                    id = "offline-q5",
                    question = "When might top-down memoization compute fewer states than bottom-up tabulation?",
                    options = listOf(
                        "When only a sparse subset of states is reachable from the target",
                        "When recursion stack depth is unbounded",
                        "When all table entries are always needed",
                        "Never; tabulation always visits fewer states"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Memoization lazily evaluates only states reachable from the initial problem call.",
                    concept = "Reachable State Space"
                )
            )
            "compose" in lower || "state hoisting" in lower || "room" in lower || "hilt" in lower -> listOf(
                UnitQuizQuestion(
                    id = "offline-q1",
                    question = "What does State Hoisting mean in Jetpack Compose?",
                    options = listOf(
                        "Moving state to a caller via value + onValueChange callbacks",
                        "Keeping all MutableState inside leaf buttons",
                        "Running SQL queries inside @Composable bodies",
                        "Using XML layouts inside LazyColumn"
                    ),
                    correctOptionIndex = 0,
                    explanation = "State hoisting replaces internal mutableStateOf with immutable parameters and event lambdas for reusability and UDF.",
                    concept = "Compose State Hoisting"
                ),
                UnitQuizQuestion(
                    id = "offline-q2",
                    question = "How does Unidirectional Data Flow (UDF) organize state and events?",
                    options = listOf(
                        "State flows down from ViewModel; events flow up from UI",
                        "UI directly mutates Room entities without ViewModels",
                        "Events flow down and databases push to DAOs only once",
                        "Composables store network credentials in RAM"
                    ),
                    correctOptionIndex = 0,
                    explanation = "UDF emits StateFlow down to composables while user interactions flow upward to the ViewModel.",
                    concept = "Unidirectional Data Flow"
                ),
                UnitQuizQuestion(
                    id = "offline-q3",
                    question = "Why do Room DAO queries return Kotlin Flow<T>?",
                    options = listOf(
                        "To turn Room into a reactive Single Source of Truth",
                        "To block the main UI thread until disk sync",
                        "To bypass @Entity compilation checks",
                        "Because SQLite cannot run INSERT queries"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Flow automatically re-emits updated query results whenever underlying tables change.",
                    concept = "Room SSOT with Flow"
                ),
                UnitQuizQuestion(
                    id = "offline-q4",
                    question = "Which annotation binds a ViewModel to Hilt dependency injection?",
                    options = listOf("@Entity", "@HiltViewModel", "@TypeConverter", "@Composable"),
                    correctOptionIndex = 1,
                    explanation = "@HiltViewModel enables Hilt to inject repository and use-case dependencies into ViewModels.",
                    concept = "Hilt ViewModel Injection"
                ),
                UnitQuizQuestion(
                    id = "offline-q5",
                    question = "Which Compose API safely collects ViewModel StateFlow in a lifecycle-aware way?",
                    options = listOf(
                        "collectAsStateWithLifecycle()",
                        "runBlocking()",
                        "Thread.sleep()",
                        "GlobalScope.launch"
                    ),
                    correctOptionIndex = 0,
                    explanation = "collectAsStateWithLifecycle automatically stops collection when the UI is in the background.",
                    concept = "Lifecycle-Aware Collection"
                )
            )
            "gradient" in lower || "cosine" in lower || "rag" in lower || "embedding" in lower -> listOf(
                UnitQuizQuestion(
                    id = "offline-q1",
                    question = "In Gradient Descent update w := w - eta * grad(L(w)), what does eta represent?",
                    options = listOf("Learning rate", "Cosine similarity", "Weight decay constant", "Embedding dimension"),
                    correctOptionIndex = 0,
                    explanation = "eta is the step size (learning rate) scaling how far parameters move opposite the gradient.",
                    concept = "Gradient Descent Learning Rate"
                ),
                UnitQuizQuestion(
                    id = "offline-q2",
                    question = "Which formula defines Cosine Similarity between normalized embedding vectors A and B?",
                    options = listOf(
                        "(A dot B) / (||A|| * ||B||)",
                        "||A - B||^2",
                        "A + B",
                        "max(A) * min(B)"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Cosine similarity measures the cosine of the angle between vectors, equal to dot product over magnitude product.",
                    concept = "Cosine Similarity"
                ),
                UnitQuizQuestion(
                    id = "offline-q3",
                    question = "What is the role of Top-K vector search in Retrieval-Augmented Generation (RAG)?",
                    options = listOf(
                        "Retrieving relevant lecture chunks to ground the LLM prompt",
                        "Deleting unused training weights",
                        "Encrypting Room databases",
                        "Replacing backpropagation"
                    ),
                    correctOptionIndex = 0,
                    explanation = "RAG retrieves semantically similar course passages and supplies them as grounded context to reduce hallucinations.",
                    concept = "RAG Grounding"
                ),
                UnitQuizQuestion(
                    id = "offline-q4",
                    question = "What trade-off does Mini-Batch Gradient Descent balance?",
                    options = listOf(
                        "Update variance vs iteration speed between full-batch and SGD",
                        "Accuracy vs screen resolution",
                        "Cosine distance vs Room schema version",
                        "JWT expiration vs database indexing"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Mini-batch descent achieves smoother gradients than SGD while remaining far faster per step than full-batch GD.",
                    concept = "Mini-Batch Optimization"
                ),
                UnitQuizQuestion(
                    id = "offline-q5",
                    question = "Dense floating-point embeddings capture what property of lecture passages?",
                    options = listOf(
                        "Semantic similarity in vector space",
                        "Exact ASCII byte length only",
                        "Font color in PDF slides",
                        "Network latency"
                    ),
                    correctOptionIndex = 0,
                    explanation = "Texts with related meaning map close together under cosine similarity in embedding space.",
                    concept = "Dense Semantic Embeddings"
                )
            )
            else -> buildCustomUnitVariedQuiz(subjectCode, folderCategory, unitLabel, notes)
        }

        return when (mode) {
            UnitQuizMode.QUICK_CHECK -> baseQuestions
            UnitQuizMode.EXAM_SCENARIO -> baseQuestions.mapIndexed { idx, q ->
                q.copy(
                    id = "exam-${idx + 1}",
                    question = if (q.question.startsWith("Exam Scenario", ignoreCase = true)) {
                        q.question
                    } else {
                        "Exam Scenario ${idx + 1}: Under production load or worst-case inputs in $unitLabel — ${q.question.replaceFirstChar { it.lowercase() }}"
                    }
                )
            }
            UnitQuizMode.RETEST_WEAK_TOPICS -> {
                if (weakTopics.isEmpty()) {
                    baseQuestions
                } else {
                    buildWeakTopicRetestQuiz(
                        unitLabel = unitLabel,
                        weakTopics = weakTopics,
                        baseQuestions = baseQuestions
                    )
                }
            }
        }
    }

    private fun buildWeakTopicRetestQuiz(
        unitLabel: String,
        weakTopics: List<String>,
        baseQuestions: List<UnitQuizQuestion>
    ): List<UnitQuizQuestion> {
        val matchedFromBank = baseQuestions.filter { q ->
            weakTopics.any { topic ->
                q.concept.contains(topic, ignoreCase = true) ||
                    topic.contains(q.concept, ignoreCase = true) ||
                    q.question.contains(topic, ignoreCase = true)
            }
        }.mapIndexed { idx, q ->
            q.copy(
                id = "weak-bank-${idx + 1}",
                question = "Weak-Topic Retest (${q.concept}): ${q.question}"
            )
        }.toMutableList()

        weakTopics.forEachIndexed { idx, topic ->
            val alreadyCovered = matchedFromBank.any {
                it.concept.contains(topic, ignoreCase = true) ||
                    it.question.contains(topic, ignoreCase = true)
            }
            if (!alreadyCovered && matchedFromBank.size < 5) {
                val variantIdx = idx % 4
                val correctText = "Verify the core invariant, boundary conditions, and asymptotic/runtime trade-offs of \"$topic\" using $unitLabel lecture examples."
                val distractors = listOf(
                    "Assume average-case intuition holds for \"$topic\" without checking edge cases",
                    "Ignore \"$topic\" preconditions because runtime checks resolve mismatches automatically",
                    "Replace \"$topic\" analysis with constant-factor micro-tweaks only"
                )
                val options = distractors.toMutableList().apply { add(variantIdx, correctText) }
                matchedFromBank += UnitQuizQuestion(
                    id = "weak-custom-${idx + 1}",
                    question = "Targeted Retest on \"$topic\" ($unitLabel): You previously struggled or missed a check involving \"$topic\". What is the critical diagnostic insight?",
                    options = options,
                    correctOptionIndex = variantIdx,
                    explanation = "Re-examining \"$topic\" through invariants and failure boundary cases closes the exact conceptual gap flagged in your query/quiz history.",
                    concept = topic.take(40)
                )
            }
        }

        val padded = matchedFromBank + baseQuestions.filter { base ->
            matchedFromBank.none { it.concept.equals(base.concept, ignoreCase = true) }
        }
        return padded.take(5)
    }

    private fun buildCustomUnitVariedQuiz(
        subjectCode: String,
        folderCategory: FolderCategory,
        unitLabel: String,
        notes: String
    ): List<UnitQuizQuestion> {
        val takeaways = extractUnitKeyTakeaways(notes)
        val firstTakeaway = takeaways.getOrElse(0) {
            "$subjectCode (${folderCategory.displayName}) focuses on core theoretical invariants and practical trade-offs."
        }
        val secondTakeaway = takeaways.getOrElse(1) {
            "Edge cases, resource constraints, and boundary conditions determine correctness under stress."
        }
        val topicHint = extractTopicKeyword(notes, unitLabel)

        return listOf(
            UnitQuizQuestion(
                id = "offline-q1",
                question = "Concept Check ($topicHint): Which statement accurately captures a primary takeaway from $unitLabel notes?",
                options = listOf(
                    "Only constant-time shortcuts matter regardless of correctness guarantees",
                    firstTakeaway,
                    "Core definitions in $unitLabel apply strictly to deprecated legacy hardware",
                    "Design assumptions can be safely ignored once code compiles"
                ),
                correctOptionIndex = 1,
                explanation = "The uploaded $unitLabel material specifically highlights this principle as foundational to understanding $topicHint.",
                concept = "$topicHint Core Principle"
            ),
            UnitQuizQuestion(
                id = "offline-q2",
                question = "True or False Scenario: Evaluating trade-offs in $topicHint requires checking both typical execution and worst-case / boundary behavior. Which verdict is justified?",
                options = listOf(
                    "False — average-case convenience always guarantees worst-case safety",
                    "False — $unitLabel concepts have zero performance or correctness trade-offs",
                    "True — boundary inputs and system constraints often expose hidden failure modes",
                    "True — because theoretical invariants never hold in real implementations"
                ),
                correctOptionIndex = 2,
                explanation = "Boundary conditions and worst-case scenarios are precisely where naive designs fail despite passing basic happy-path tests.",
                concept = "Boundary & Edge-Case Check"
            ),
            UnitQuizQuestion(
                id = "offline-q3",
                question = "Comparison Question: Why does $unitLabel emphasize contrasting alternative approaches rather than memorizing a single rule?",
                options = listOf(
                    "Because different workloads trade off latency, memory overhead, and implementation complexity",
                    "Because every engineering approach has identical runtime and space complexity",
                    "Because trade-offs only affect UI styling, never backend or algorithmic correctness",
                    "So students can skip verifying base cases during assessments"
                ),
                correctOptionIndex = 0,
                explanation = "Selecting the right technique depends on workload constraints—balancing time, space, concurrency, and failure recovery.",
                concept = "Approach Trade-Offs"
            ),
            UnitQuizQuestion(
                id = "offline-q4",
                question = "Application Check: When applying \"$secondTakeaway\" in a live system or exam trace, what is the strongest diagnostic first step?",
                options = listOf(
                    "Remove all logging and assertions to mask edge-case failures",
                    "Skip verifying preconditions and rely solely on default compiler flags",
                    "Guess output values without tracing intermediate state transitions",
                    "Trace state transitions against explicit invariants and boundary inputs"
                ),
                correctOptionIndex = 3,
                explanation = "Verifying state transitions against explicit invariants catches regressions and boundary violations immediately.",
                concept = "Execution & Invariant Trace"
            ),
            UnitQuizQuestion(
                id = "offline-q5",
                question = "Key Takeaway Synthesis: Which study strategy best validates mastery of $unitLabel before an exam?",
                options = listOf(
                    "Reading slide titles once without testing edge-case scenarios",
                    "Testing yourself on why an invariant holds, when it breaks, and comparing competing designs",
                    "Memorizing slide numbering instead of underlying mechanisms",
                    "Avoiding diagnostic practice questions on weak concepts"
                ),
                correctOptionIndex = 1,
                explanation = "Explaining why a design works, identifying failure edge cases, and comparing alternatives proves deep conceptual mastery.",
                concept = "$unitLabel Synthesis"
            )
        )
    }

    private fun extractUnitKeyTakeaways(notes: String): List<String> {
        if (notes.isBlank()) return emptyList()
        return notes
            .lines()
            .filterNot { it.trim().startsWith("[Chunk:") || it.trim().startsWith("[Material:") }
            .joinToString(" ")
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.length in 35..160 }
            .distinct()
            .take(3)
    }

    private fun extractTopicKeyword(notes: String, fallback: String): String {
        val cleanedLine = notes.lines()
            .firstOrNull { it.startsWith("[Chunk:") || it.startsWith("[Material:") }
            ?.substringAfter("•")
            ?.substringBefore(".")
            ?.replace("_", " ")
            ?.trim()
        return cleanedLine?.takeIf { it.length in 3..32 } ?: fallback
    }

    companion object {
        private const val QUIZ_SYSTEM_PROMPT =
            "You are a senior university computer science professor authoring rigorous exam-level multiple-choice questions strictly from the supplied lecture notes. " +
                "Focus on conceptual depth ('why' mechanisms work, engineering trade-offs, asymptotic/edge-case behavior, and concrete code or architecture tracing)—never ask trivial fill-in-the-blank or verbatim definition recall questions. " +
                "Return ONLY a valid JSON array with no surrounding markdown or commentary."

        private fun buildQuizPrompt(
            subjectCode: String,
            folderCategory: FolderCategory,
            notes: String,
            mode: UnitQuizMode,
            weakTopics: List<String>
        ): String = buildString {
            val modeDirective = when (mode) {
                UnitQuizMode.QUICK_CHECK ->
                    "MODE: Quick 5-Q Check — create crisp, balanced university-level conceptual and application MCQs across key unit topics."
                UnitQuizMode.EXAM_SCENARIO ->
                    "MODE: Exam Scenario Mode — every question MUST involve a multi-step engineering scenario, code/execution trace, failure-mode diagnosis, or asymptotic/architectural trade-off."
                UnitQuizMode.RETEST_WEAK_TOPICS -> if (weakTopics.isNotEmpty()) {
                    "MODE: Adaptive Weak-Topic Retest — prioritize diagnosing and testing the student's prior missed/low-confidence topics listed below from fresh conceptual angles."
                } else {
                    "MODE: Adaptive Diagnostic Retest — target the subtle misconceptions and tricky invariants in this unit that students most often miss."
                }
            }
            appendLine("Create exactly 5 challenging, university-exam-level conceptual and application/scenario MCQs for $subjectCode (${folderCategory.displayName}) grounded strictly in the lecture notes below.")
            appendLine(modeDirective)
            if (mode == UnitQuizMode.RETEST_WEAK_TOPICS && weakTopics.isNotEmpty()) {
                appendLine("WEAK TOPICS TO TARGET (${weakTopics.size}):")
                weakTopics.forEach { appendLine("- $it") }
            }
            appendLine("Return ONLY a JSON array of 5 objects with these exact keys:")
            appendLine("""[{"id":"q1","question":"...","options":["...","...","...","..."],"correctOptionIndex":0,"explanation":"...","concept":"Short 2-4 word topic name"}]""")
            appendLine("Strict Quality Rules:")
            appendLine("- Cover a mix of: (1) causal 'why/how' reasoning, (2) comparing trade-offs between two approaches, (3) tricky edge cases / failure modes / complexity, (4) tracing real code or architectural behavior, and (5) debugging a realistic misconception.")
            appendLine("- Never generate trivial fill-in-the-blank or obvious throwaway distractors; all 4 options must be distinct, technical, and plausible.")
            appendLine("- Distribute correctOptionIndex across 0, 1, 2, and 3 (do NOT place every correct answer at index 0).")
            appendLine("- Keep each explanation to 1–2 crisp sentences explaining why the winning option is right (and why the tempting distractor fails).")
            appendLine()
            appendLine("UNIT LECTURE NOTES:")
            append(notes)
        }
    }
}
