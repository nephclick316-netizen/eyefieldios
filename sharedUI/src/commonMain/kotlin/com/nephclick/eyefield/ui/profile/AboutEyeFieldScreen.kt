package com.nephclick.eyefield.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.nephclick.eyefield.ui.components.AppIcons
import com.nephclick.eyefield.utils.GlobalState
import com.nephclick.eyefield.utils.UpdateCheckResult
import com.nephclick.eyefield.utils.rememberAppVersionInfo
import com.nephclick.eyefield.utils.rememberOpenAppStore
import com.nephclick.eyefield.utils.rememberPlayStoreUpdateChecker
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.logo
import org.jetbrains.compose.resources.painterResource

class AboutEyeFieldScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val uriHandler = LocalUriHandler.current
        val isFr = GlobalState.currentLanguage.value == "fr"
        val versionInfo = rememberAppVersionInfo()
        var updateResult by remember { mutableStateOf<UpdateCheckResult>(UpdateCheckResult.Idle) }
        val checkForUpdates = rememberPlayStoreUpdateChecker { res -> updateResult = res }
        val openStore = rememberOpenAppStore()

        val features = if (isFr) {
            listOf(
                Triple("Echoes & Pulses", "Réseau social en temps réel", "Partagez des photos, vidéos et Pulses de 24h, réagissez avec des applaudissements et emojis, et échangez via des commentaires avec réponses et mentions J'aime."),
                Triple("Discussions Privées", "Mode confidentialité par défaut", "Vos messages envoyés s'effacent après 5 secondes et les messages reçus après 60 secondes de lecture, avec blocage des captures d'écran, notes vocales et envoi de médias en direct dans la bulle."),
                Triple("Appels HD Voix & Vidéo", "Fluides même sur réseau faible", "Appels audio et vidéo haute définition avec bascule haut-parleur/écouteur, mode réseau faible automatique, choix Plein écran ou Notification, et journaux d'appels privés auto-supprimés après 5 secondes."),
                Triple("Cascadea Marketplace", "Commerce africain et mondial", "Achetez et vendez dans 37 devises avec conversion en direct et drapeaux, éditions limitées, recherche visuelle, avis vérifiés et discussion directe avec le vendeur."),
                Triple("Endocard IA", "Votre compagnon virtuel vocal", "Agent IA intégré à commande vocale (onde sonore), capable d'analyser vos photos ou votre Caméra Live pour trouver instantanément des produits Cascadea et publications Echoes."),
                Triple("Kope & Réservations", "Services intégrés", "Accès à la liste d'attente du portefeuille Kope et aux réservations de services directement depuis EyeField.")
            )
        } else {
            listOf(
                Triple("Echoes & Pulses", "Real-Time Social Feed", "Share photos, videos, and 24-hour Pulses, react with applause and emojis, and connect through threaded comment replies and comment likes."),
                Triple("Privacy-First Chats", "Disappearing by Default", "Messages you send vanish after 5 seconds and received messages self-delete 60 seconds after reading — with screenshot blocking, voice notes, and WhatsApp-style inline bubble upload progress."),
                Triple("HD Voice & Video Calls", "Resilient on Weak Networks", "Crystal-clear voice and video calls with speaker/earpiece switching, automatic weak-network audio fallback, customizable Full-Screen or Notification Popup alerts, and 5s auto-deleting private call logs."),
                Triple("Cascadea Marketplace", "African & Global Commerce", "Buy and sell across 37 currencies with live conversion and flag badges, limited-edition drops, visual product search, verified reviews, and direct seller messaging."),
                Triple("Endocard AI Agent", "Voice & Camera Virtual Companion", "Built-in voice-first AI agent with live soundwave interaction, Photo upload, and Live Camera vision search that finds matching Cascadea products and Echoes posts in real time."),
                Triple("Kope & Bookings", "Integrated Services", "Seamless access to the Kope wallet waitlist and in-app service bookings right inside EyeField.")
            )
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = if (isFr) "À propos d'EyeField" else "About EyeField",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = AppIcons.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp)
            ) {
                // Hero Card: Logo + Name + Version + Update Button
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                painter = painterResource(Res.drawable.logo),
                                contentDescription = "EyeField",
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(22.dp))
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "EyeField",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (isFr) "par Luhande Platforms" else "by Luhande Platforms",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))

                            // Live Version Pill
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = "Version ${versionInfo.versionName} (Build ${versionInfo.versionCode})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = if (isFr) {
                                    "EyeField est la super-application tout-en-un de Luhande Platforms réunissant réseau social, messagerie confidentielle, appels HD, marketplace multi-devises et compagnon IA vocal."
                                } else {
                                    "EyeField is the all-in-one super-app by Luhande Platforms uniting social discovery, privacy-first messaging, HD calling, a multi-currency marketplace, and a voice-first AI companion."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            // Check for Updates Button
                            Button(
                                onClick = { checkForUpdates() },
                                enabled = updateResult !is UpdateCheckResult.Checking,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                if (updateResult is UpdateCheckResult.Checking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = if (isFr) "Vérification sur Play Store..." else "Checking Play Store...",
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Icon(
                                        imageVector = AppIcons.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isFr) "Vérifier les mises à jour" else "Check for Updates",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Update Status Feedback
                            when (val res = updateResult) {
                                is UpdateCheckResult.UpToDate -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color(0xFF10B981).copy(alpha = 0.12f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.CheckCircle,
                                                contentDescription = null,
                                                tint = Color(0xFF10B981),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isFr) "Vous utilisez déjà la dernière version !" else "You're on the latest version!",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = Color(0xFF059669)
                                            )
                                        }
                                    }
                                }
                                is UpdateCheckResult.UpdateAvailable -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (isFr) "Nouvelle mise à jour disponible ! Ouverture du Play Store..." else "New update available! Opening Google Play Store...",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                is UpdateCheckResult.OpenedStore -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = if (isFr) "Google Play Store ouvert pour vérifier les mises à jour." else res.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                else -> {}
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(onClick = { openStore() }) {
                                Text(
                                    text = if (isFr) "Voir EyeField sur Google Play Store" else "View EyeField on Google Play Store",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Section Title: Inside EyeField
                item {
                    Text(
                        text = if (isFr) "TOUT CE QU'OFFRE EYEFIELD" else "WHAT'S INSIDE EYEFIELD",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                // Feature Cards
                items(features.size) { index ->
                    val (title, subtitle, desc) = features[index]
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(10.dp)
                                ) {}
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }

                // App & Developer Metadata Card
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isFr) "Informations techniques" else "App Information",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${if (isFr) "Développeur" else "Developer"}: Luhande Platforms",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${if (isFr) "Version installée" else "Installed Version"}: ${versionInfo.versionName} (${versionInfo.versionCode})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Package ID: com.nephclick.eyefield",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = {
                                    try { uriHandler.openUri("https://eyefield.pro") } catch (_: Throwable) {}
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = "https://eyefield.pro",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "© 2026 Luhande Platforms. ${if (isFr) "Tous droits réservés." else "All rights reserved."}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
