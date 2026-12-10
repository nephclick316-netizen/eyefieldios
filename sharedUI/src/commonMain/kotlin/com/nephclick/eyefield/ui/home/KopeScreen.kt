package com.nephclick.eyefield.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.KopeCompany
import com.nephclick.eyefield.models.KopeIndividual
import com.nephclick.eyefield.theme.KopeHeroEnd
import com.nephclick.eyefield.theme.KopeHeroMid
import com.nephclick.eyefield.theme.KopeHeroStart
import com.nephclick.eyefield.theme.KopePromoBg
import com.nephclick.eyefield.ui.components.AppIcons
import com.nephclick.eyefield.ui.components.IosSlidingPicker
import eyefield.sharedui.generated.resources.*
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

class KopeScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val coroutineScope = rememberCoroutineScope()
        val isDark = com.nephclick.eyefield.utils.GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()

        var selectedTabIndex by remember { mutableStateOf(0) } // 0: Company, 1: Individual
        val tabs = listOf(
            stringResource(Res.string.kope_company),
            stringResource(Res.string.kope_individual)
        )

        var businessName by remember { mutableStateOf("") }
        var email by remember { mutableStateOf(Supabase.client.auth.currentSessionOrNull()?.user?.email ?: "") }
        var phoneNumber by remember { mutableStateOf("") }

        val countries = com.nephclick.eyefield.utils.CountriesData.allCountriesWithFlags
        var selectedCountry by remember { mutableStateOf("") }
        var showCountryDropdown by remember { mutableStateOf(false) }

        val isFr = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
        val customGoalOption = if (isFr) "Objectif personnalisé" else "Custom Goal"
        val companyGoals = if (isFr) {
            listOf(
                "Obtenir plus de clients",
                "Gagner en visibilité sur les réseaux sociaux",
                "Image de marque de l'entreprise",
                "Lancement de produit & ventes",
                "Recrutement & partenariats",
                customGoalOption
            )
        } else {
            listOf(
                "Getting more clients",
                "Get more visible on social media",
                "Company Branding",
                "Product Launch & Sales",
                "Recruiting & Partnerships",
                customGoalOption
            )
        }
        val personalGoals = if (isFr) {
            listOf(
                "Image de marque personnelle",
                "Développer mon audience sur les réseaux sociaux",
                "Promouvoir mes services en ligne / Freelance",
                "Promouvoir mes produits ou créations",
                "Évolution de carrière & réseautage",
                customGoalOption
            )
        } else {
            listOf(
                "Personal Branding",
                "Grow My Audience on Social Media",
                "Promote My Online Services / Freelance",
                "Promote My Products or Art",
                "Career & Networking Growth",
                customGoalOption
            )
        }
        val activeGoals = if (selectedTabIndex == 0) companyGoals else personalGoals
        var selectedGoal by remember { mutableStateOf("") }
        var showGoalDropdown by remember { mutableStateOf(false) }
        var customGoal by remember { mutableStateOf("") }
        LaunchedEffect(selectedTabIndex, isFr) {
            if (selectedGoal.isNotBlank() && selectedGoal !in activeGoals) {
                selectedGoal = ""
            }
        }

        var isSubmitting by remember { mutableStateOf(false) }
        var errorMessage by remember { mutableStateOf<String?>(null) }
        var showEyeFieldOneDialog by remember { mutableStateOf(false) }
        var showWaitlistSuccessDialog by remember { mutableStateOf(false) }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "KOPE",
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = { navigator.pop() }) {
                            Text(stringResource(Res.string.back), color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Hero Card — Reference Image 4 lavender-to-amber gradient design language
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.linearGradient(
                                colors = if (isDark) {
                                    listOf(Color(0xFF2B2344), Color(0xFF232B2E), Color(0xFF3E351A))
                                } else {
                                    listOf(KopeHeroStart, KopeHeroMid, KopeHeroEnd)
                                }
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.White,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.Money,
                                        contentDescription = "EyeField KOPE",
                                        tint = if (isDark) Color(0xFFF4EE8A) else Color(0xFF141A14),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "EyeField KOPE",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                    color = if (isDark) Color.White else Color(0xFF141A14)
                                )
                                Text(
                                    text = stringResource(Res.string.kope_hero_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDark) Color.White.copy(alpha = 0.8f) else Color(0xFF2B312B)
                                )
                            }
                        }
                    }
                }

                // EyeField One Featured Promo Card — Reference Image 4 pastel promo banner
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (isDark) Color(0xFF262A22) else KopePromoBg,
                    border = BorderStroke(
                        1.dp,
                        if (isDark) Color(0xFFF4EE8A).copy(alpha = 0.25f) else Color(0xFFEBD38C)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showEyeFieldOneDialog = true }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.eyefield_one_badge),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isDark) Color(0xFFF4EE8A) else Color(0xFF6B4F00)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(Res.string.eyefield_one_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                                color = if (isDark) Color.White else Color(0xFF141A14)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(Res.string.eyefield_one_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF423B26)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = { showEyeFieldOneDialog = true },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDark) Color(0xFFF4EE8A) else Color(0xFF141A14),
                                contentColor = if (isDark) Color(0xFF141A14) else Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(Res.string.eyefield_one_button),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }

                // Segmented Pill Tabs — Reference Image 4 style
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tabs.forEachIndexed { index, title ->
                            val selected = selectedTabIndex == index
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                shadowElevation = if (selected) 2.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selectedTabIndex = index }
                            ) {
                                Text(
                                    text = title,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                // Form Card
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlinedTextField(
                            value = businessName,
                            onValueChange = { businessName = it },
                            label = { Text(if (selectedTabIndex == 0) stringResource(Res.string.company_name) else stringResource(Res.string.your_name)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true
                        )

                        // Country Selector (iOS Sliding Picker)
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = selectedCountry,
                                onValueChange = {},
                                readOnly = true,
                                enabled = false,
                                label = { Text(stringResource(Res.string.country)) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = AppIcons.ChevronDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            )
                            Box(modifier = Modifier.matchParentSize().clickable { showCountryDropdown = true })
                        }

                        OutlinedTextField(
                            value = phoneNumber,
                            onValueChange = { phoneNumber = it },
                            label = { Text(stringResource(Res.string.phone_number)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(stringResource(Res.string.email)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true
                        )

                        if (selectedTabIndex == 0) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = selectedGoal,
                                    onValueChange = {},
                                    readOnly = true,
                                    enabled = false,
                                    label = { Text(stringResource(Res.string.campaign_goal)) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = AppIcons.ChevronDown,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                Box(modifier = Modifier.matchParentSize().clickable { showGoalDropdown = true })
                            }

                            if (selectedGoal == customGoalOption) {
                                OutlinedTextField(
                                    value = customGoal,
                                    onValueChange = { if (it.length <= 150) customGoal = it },
                                    label = { Text(stringResource(Res.string.describe_custom_goal)) },
                                    modifier = Modifier.fillMaxWidth().height(100.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    maxLines = 4
                                )
                                Text(
                                    "${customGoal.length}/150",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.End)
                                )
                            }
                        } else {
                            // Personal / Individual objectives dropdown (matching Company section)
                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = selectedGoal,
                                    onValueChange = {},
                                    readOnly = true,
                                    enabled = false,
                                    label = { Text(stringResource(Res.string.campaign_goal)) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = AppIcons.ChevronDown,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                Box(modifier = Modifier.matchParentSize().clickable { showGoalDropdown = true })
                            }

                            if (selectedGoal == customGoalOption) {
                                OutlinedTextField(
                                    value = customGoal,
                                    onValueChange = { if (it.length <= 150) customGoal = it },
                                    label = { Text(stringResource(Res.string.describe_custom_goal)) },
                                    modifier = Modifier.fillMaxWidth().height(100.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    maxLines = 4
                                )
                                Text(
                                    "${customGoal.length}/150",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.End)
                                )
                            }
                        }

                        val fillRequiredMsg = stringResource(Res.string.error_fill_all_fields)
                        Button(
                            onClick = {
                                if (businessName.isBlank() || email.isBlank()) {
                                    errorMessage = fillRequiredMsg
                                    return@Button
                                }
                                coroutineScope.launch {
                                    isSubmitting = true
                                    errorMessage = null
                                    try {
                                        val uid = Supabase.currentUserId() ?: "guest"
                                        val goalText = if (selectedGoal == customGoalOption) customGoal else selectedGoal
                                        // Include contact info so Admin Dashboard has complete applicant details
                                        val richDescription = buildString {
                                            if (goalText.isNotBlank()) append(goalText)
                                            if (email.isNotBlank()) append(" | Email: $email")
                                            if (phoneNumber.isNotBlank()) append(" | Phone: $phoneNumber")
                                        }
                                        if (selectedTabIndex == 0) {
                                            Supabase.saveKopeCompany(
                                                KopeCompany(
                                                    userId = uid,
                                                    companyName = businessName.trim(),
                                                    country = selectedCountry.ifBlank { "Not specified" },
                                                    description = richDescription
                                                )
                                            )
                                        } else {
                                            Supabase.saveKopeIndividual(
                                                KopeIndividual(
                                                    userId = uid,
                                                    fullName = businessName.trim(),
                                                    country = selectedCountry.ifBlank { "Not specified" },
                                                    description = richDescription
                                                )
                                            )
                                        }
                                        showWaitlistSuccessDialog = true
                                    } catch (e: Exception) {
                                        errorMessage = e.message ?: "Submission failed"
                                    } finally {
                                        isSubmitting = false
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Text(
                                    stringResource(Res.string.submit_request),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }

        if (showCountryDropdown) {
            IosSlidingPicker(
                title = stringResource(Res.string.country),
                items = countries,
                selectedItem = selectedCountry,
                searchable = true,
                searchPlaceholder = "Search 195 countries or dial code...",
                onItemSelected = { country ->
                    selectedCountry = country
                    val code = country.substringAfter("(").substringBefore(")")
                    if (phoneNumber.isBlank() || phoneNumber.startsWith("+")) {
                        phoneNumber = "$code "
                    }
                },
                onDismissRequest = { showCountryDropdown = false }
            )
        }

        if (showGoalDropdown) {
            IosSlidingPicker(
                title = stringResource(Res.string.campaign_goal),
                items = activeGoals,
                selectedItem = selectedGoal,
                onItemSelected = { selectedGoal = it },
                onDismissRequest = { showGoalDropdown = false }
            )
        }

        // EyeField One — Coming Soon Dialog
        if (showEyeFieldOneDialog) {
            AlertDialog(
                onDismissRequest = { showEyeFieldOneDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Money,
                                contentDescription = "EyeField One",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = stringResource(Res.string.eyefield_one_coming_soon_title),
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Text(
                        text = stringResource(Res.string.eyefield_one_coming_soon_body),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { showEyeFieldOneDialog = false },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(stringResource(Res.string.ok))
                    }
                }
            )
        }

        // KOPE Waitlist Confirmation Dialog
        if (showWaitlistSuccessDialog) {
            AlertDialog(
                onDismissRequest = {
                    showWaitlistSuccessDialog = false
                    navigator.pop()
                },
                containerColor = MaterialTheme.colorScheme.surface,
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF10B981).copy(alpha = 0.15f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = stringResource(Res.string.kope_waitlist_title),
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Text(
                        text = stringResource(Res.string.kope_waitlist_body),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showWaitlistSuccessDialog = false
                            navigator.pop()
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(stringResource(Res.string.ok))
                    }
                }
            )
        }
    }
}
