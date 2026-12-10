package com.nephclick.eyefield.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.ui.home.ProductDetailsScreen
import com.nephclick.eyefield.utils.BusinessAnalytics
import com.nephclick.eyefield.utils.BusinessSnapshot
import com.nephclick.eyefield.utils.CurrencyConverter
import com.nephclick.eyefield.utils.EndocardAgent
import com.nephclick.eyefield.utils.GlobalState
import eyefield.sharedui.generated.resources.*
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource

/** The AI report, as JSON from the model. */
@Serializable
data class BusinessReport(
    val score: Int = 0,
    val headline: String = "",
    val summary: String = "",
    val strengths: List<String> = emptyList(),
    val improvements: List<Improvement> = emptyList(),
    val pricing: List<String> = emptyList(),
    val marketing: List<String> = emptyList(),
    @SerialName("product_tips") val productTips: List<ProductTip> = emptyList(),
    @SerialName("next_steps") val nextSteps: List<String> = emptyList()
) {
    @Serializable
    data class Improvement(val title: String = "", val detail: String = "", val impact: String = "medium")

    @Serializable
    data class ProductTip(@SerialName("product_id") val productId: String = "", val name: String = "", val tips: List<String> = emptyList())
}

private val reportJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

private fun parseReport(text: String?): BusinessReport? {
    if (text.isNullOrBlank()) return null
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return try { reportJson.decodeFromString<BusinessReport>(text.substring(start, end + 1)) } catch (_: Exception) { null }
}

private fun analysisPrompt(language: String) = buildString {
    appendLine("You are Endocard's business advisor for a seller on Cascadea, EyeField's marketplace (mostly East Africa; prices often in UGX).")
    appendLine(if (language == "fr") "Write every text value in French." else "Write every text value in English.")
    appendLine("Use ONLY the data and the seller's notes given. Be specific and practical: name their products, quote their numbers, give actions they can do this week in the app (photos, descriptions, prices, limited offers, Echoes posts, replying to reviews).")
    appendLine("score (0-100) reflects listing quality, engagement (likes, reviews, followers), price fit versus similar listings and completeness.")
    appendLine("Return ONLY one JSON object, no other text, with exactly this shape:")
    appendLine("""{"score": 0, "headline": "one sentence", "summary": "2-3 sentences", "strengths": ["..."], "improvements": [{"title": "...", "detail": "...", "impact": "high|medium|low"}], "pricing": ["..."], "marketing": ["..."], "product_tips": [{"product_id": "...", "name": "...", "tips": ["..."]}], "next_steps": ["3-5 concrete steps"]}""")
}

/**
 * Business Insights: the seller's real Cascadea numbers, problems detected on the phone, and an
 * AI analysis (Endocard, via the endocard-ai Edge Function) they can enrich with their own notes
 * and follow up with questions.
 */
class BusinessInsightsScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()
        val userId = Supabase.currentUserId()
        val language = GlobalState.currentLanguage.value
        val currency = GlobalState.selectedCurrency.value

        var snapshot by remember { mutableStateOf<BusinessSnapshot?>(null) }
        var loading by remember { mutableStateOf(true) }
        var info by remember { mutableStateOf("") }
        var infoSaved by remember { mutableStateOf(true) }
        var report by remember { mutableStateOf<BusinessReport?>(null) }
        var reportDate by remember { mutableStateOf<String?>(null) }
        var analyzing by remember { mutableStateOf(false) }
        var errorText by remember { mutableStateOf<String?>(null) }
        var question by remember { mutableStateOf("") }
        var asking by remember { mutableStateOf(false) }
        val qa = remember { mutableStateListOf<Pair<String, String>>() }
        var askHistory by remember { mutableStateOf<List<JsonObject>>(emptyList()) }

        val errLimit = stringResource(Res.string.endocard_daily_limit)
        val errNet = stringResource(Res.string.endocard_no_internet)
        val errGeneric = stringResource(Res.string.endocard_error)
        val errNotConfigured = stringResource(Res.string.ai_unavailable_msg)
        fun errorFor(code: String?) = when (code) {
            "daily_limit" -> errLimit
            "network", "not_signed_in" -> errNet
            "not_configured" -> errNotConfigured
            else -> errGeneric
        }

        LaunchedEffect(userId) {
            if (userId == null) { loading = false; return@LaunchedEffect }
            try {
                Supabase.fetchBusinessAiContext(userId)?.let { ctx ->
                    info = ctx.info
                    report = parseReport(ctx.lastReport)
                    reportDate = ctx.lastReportAt?.take(10)
                }
                snapshot = BusinessAnalytics.snapshot(userId)
            } catch (_: Exception) {}
            loading = false
        }

        fun analyze() {
            val uid = userId ?: return
            val snap = snapshot ?: return
            analyzing = true
            errorText = null
            scope.launch {
                val user = buildString {
                    appendLine("Seller's own notes about their business:")
                    appendLine(info.ifBlank { "(none)" })
                    appendLine()
                    appendLine("Cascadea data:")
                    append(BusinessAnalytics.toPromptText(snap))
                }
                val result = EndocardAgent.complete(analysisPrompt(language), EndocardAgent.textMessage("user", user), task = "business")
                val parsed = if (result.error == null) parseReport(result.text) else null
                if (parsed != null) {
                    report = parsed
                    val now = com.nephclick.eyefield.models.getIsoTimestamp()
                    reportDate = now.take(10)
                    Supabase.saveBusinessAiContext(
                        Supabase.BusinessAiContext(userId = uid, info = info, lastReport = result.text, lastReportAt = now)
                    )
                    infoSaved = true
                    askHistory = emptyList()
                } else {
                    errorText = errorFor(result.error)
                }
                analyzing = false
            }
        }

        fun ask() {
            val snap = snapshot ?: return
            val q = question.trim()
            if (q.isBlank() || asking) return
            question = ""
            asking = true
            scope.launch {
                val system = buildString {
                    appendLine("You are Endocard, a friendly, practical business advisor for this Cascadea seller.")
                    appendLine(if (language == "fr") "Answer in French." else "Answer in English.")
                    appendLine("Answer in a few short paragraphs, plain text, no markdown. Use only this data:")
                    appendLine("Seller notes: ${info.ifBlank { "(none)" }}")
                    appendLine(BusinessAnalytics.toPromptText(snap))
                    report?.let { appendLine("Latest analysis: ${it.headline} ${it.summary}") }
                }
                val result = EndocardAgent.run(system, askHistory, EndocardAgent.textMessage("user", q), emptyList(), task = "business")
                if (result.error == null) askHistory = result.history
                qa += q to (if (result.error == null) result.text else errorFor(result.error))
                asking = false
            }
        }

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(stringResource(Res.string.business_insights), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        TextButton(onClick = { navigator?.pop() }) { Text(stringResource(Res.string.back)) }
                    }
                )
            }
        ) { padding ->
            if (loading) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Scaffold
            }
            val snap = snapshot
            if (snap == null || snap.products.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.business_no_products), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Scaffold
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Numbers
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatTile(stringResource(Res.string.business_views_30d), "${snap.totalViews}", Modifier.weight(1f))
                        StatTile(stringResource(Res.string.business_contacts_30d), "${snap.totalContacts}", Modifier.weight(1f))
                        StatTile(
                            stringResource(Res.string.business_contact_rate),
                            if (snap.totalViews > 0) "${(snap.totalContacts * 100 / snap.totalViews)}%" else "-",
                            Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatTile(stringResource(Res.string.business_listings), "${snap.products.size}", Modifier.weight(1f))
                        StatTile(stringResource(Res.string.business_likes), "${snap.totalLikes}", Modifier.weight(1f))
                        StatTile(stringResource(Res.string.business_reviews), "${snap.totalReviews}", Modifier.weight(1f))
                        StatTile(stringResource(Res.string.business_rating), if (snap.totalReviews > 0) "${(snap.averageRating * 10).toInt() / 10.0}" else "-", Modifier.weight(1f))
                        StatTile(stringResource(Res.string.business_followers), "${snap.followers}", Modifier.weight(1f))
                    }
                }

                // Score
                report?.let { r ->
                    item {
                        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(64.dp).clip(CircleShape).background(scoreColor(r.score)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("${r.score.coerceIn(0, 100)}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
                                }
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text(stringResource(Res.string.business_score), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                                    Text(r.headline, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    if (r.summary.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(r.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    reportDate?.let {
                                        Spacer(Modifier.height(4.dp))
                                        Text(stringResource(Res.string.business_last_analyzed, it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Seller's notes for the AI
                item {
                    Surface(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(stringResource(Res.string.business_tell_endocard), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = info,
                                onValueChange = { info = it.take(4000); infoSaved = false },
                                placeholder = { Text(stringResource(Res.string.business_info_hint), style = MaterialTheme.typography.bodySmall) },
                                minLines = 3,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    enabled = !infoSaved && userId != null,
                                    onClick = {
                                        val uid = userId ?: return@TextButton
                                        scope.launch {
                                            if (Supabase.saveBusinessAiContext(Supabase.BusinessAiContext(userId = uid, info = info))) infoSaved = true
                                        }
                                    }
                                ) {
                                    Text(stringResource(if (infoSaved && info.isNotBlank()) Res.string.business_saved else Res.string.business_save_info))
                                }
                            }
                        }
                    }
                }

                // Analyze
                item {
                    Button(onClick = { analyze() }, enabled = !analyzing, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                        if (analyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(Res.string.business_analyzing))
                        } else {
                            Text(stringResource(if (report == null) Res.string.business_analyze else Res.string.business_reanalyze), fontWeight = FontWeight.Bold)
                        }
                    }
                    errorText?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }

                // Report sections
                report?.let { r ->
                    if (r.improvements.isNotEmpty()) item {
                        Section(stringResource(Res.string.business_improvements)) {
                            r.improvements.forEach { imp ->
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(imp.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        ImpactChip(imp.impact)
                                    }
                                    if (imp.detail.isNotBlank()) Text(imp.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (r.strengths.isNotEmpty()) item { Section(stringResource(Res.string.business_strengths)) { Bullets(r.strengths) } }
                    if (r.pricing.isNotEmpty()) item { Section(stringResource(Res.string.business_pricing)) { Bullets(r.pricing) } }
                    if (r.marketing.isNotEmpty()) item { Section(stringResource(Res.string.business_marketing)) { Bullets(r.marketing) } }
                    if (r.nextSteps.isNotEmpty()) item { Section(stringResource(Res.string.business_next_steps)) { Bullets(r.nextSteps, numbered = true) } }
                }

                // Listings with detected issues and AI tips
                item { Text(stringResource(Res.string.business_products), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
                items(snap.products, key = { it.product.id }) { insight ->
                    val p = insight.product
                    val tips = report?.productTips?.firstOrNull { it.productId == p.id || it.name.equals(p.name, ignoreCase = true) }?.tips.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().clickable { navigator?.push(ProductDetailsScreen(p.id)) }
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = p.mediaUrls.firstOrNull(),
                                    contentDescription = null,
                                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(CurrencyConverter.formatConverted(p.currentPrice, p.currency, currency), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "${insight.views} ${stringResource(Res.string.business_views_30d)}  ·  ${insight.contacts} ${stringResource(Res.string.business_contacts_30d)}  ·  ${p.likesCount} ${stringResource(Res.string.business_likes)}  ·  ${insight.reviewCount} ${stringResource(Res.string.business_reviews)}  ·  ${p.mediaUrls.size} photos",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (insight.issues.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(Res.string.business_detected_issues), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                                Bullets(insight.issues)
                            }
                            if (tips.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(Res.string.business_ai_tips), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Bullets(tips)
                            }
                        }
                    }
                }

                // Follow-up questions
                items(qa) { (q, a) ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(q, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text(a, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        placeholder = { Text(stringResource(Res.string.business_ask_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (asking) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            else TextButton(onClick = { ask() }, enabled = question.isNotBlank()) { Text("Ask") }
                        },
                        maxLines = 4
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    @Composable
    private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), modifier = modifier) {
            Column(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
        Surface(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                content()
            }
        }
    }

    @Composable
    private fun Bullets(lines: List<String>, numbered: Boolean = false) {
        lines.forEachIndexed { i, line ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(if (numbered) "${i + 1}." else "•", modifier = Modifier.width(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    @Composable
    private fun ImpactChip(impact: String) {
        val (label, color) = when (impact.lowercase()) {
            "high" -> stringResource(Res.string.business_impact_high) to Color(0xFFDC2626)
            "low" -> stringResource(Res.string.business_impact_low) to Color(0xFF6B7280)
            else -> stringResource(Res.string.business_impact_medium) to Color(0xFFD97706)
        }
        Surface(shape = RoundedCornerShape(8.dp), color = color.copy(alpha = 0.14f)) {
            Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }

    private fun scoreColor(score: Int): Color = when {
        score >= 75 -> Color(0xFF16A34A)
        score >= 50 -> Color(0xFFD97706)
        else -> Color(0xFFDC2626)
    }
}
