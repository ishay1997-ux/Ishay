package com.example.ui

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.example.data.*
import com.example.network.SongJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// Screen Sealed class representing routes
sealed class Screen(val route: String) {
    object Setlist : Screen("setlist")
    object GigShow : Screen("gig")
    object Metronome : Screen("metronome")
    object Settings : Screen("settings")
    object SongDetail : Screen("song/{songId}") {
        fun createRoute(songId: Int) = "song/$songId"
    }
}

// Check if lyrics contain Hebrew
fun isTextHebrew(text: String): Boolean {
    return text.any { it in '\u0590'..'\u05FF' }
}

// Parses string to structured lyrics
data class ParsedLine(
    val index: Int,
    val text: String,
    val isHeader: Boolean,
    val headerName: String?,
    val relativeTimeMs: Long,
    val durationMs: Long
)

fun parseLyrics(lyricsText: String, bpm: Int): List<ParsedLine> {
    val lines = lyricsText.split("\n")
    val result = mutableListOf<ParsedLine>()
    var readableLineIndex = 0
    var currentHeaderName: String? = null

    // By default, let's estimate 8 beats (2 measures of 4/4) per lyric line at the current BPM
    val safeBpm = bpm.coerceAtLeast(1)
    val beatDurationMs = (60_000L / safeBpm).coerceAtLeast(1)
    val lineDurationMs = 8 * beatDurationMs

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) continue
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            currentHeaderName = trimmed.substring(1, trimmed.length - 1)
            result.add(
                ParsedLine(
                    index = result.size,
                    text = trimmed,
                    isHeader = true,
                    headerName = currentHeaderName,
                    relativeTimeMs = readableLineIndex * lineDurationMs,
                    durationMs = 0L
                )
            )
        } else {
            result.add(
                ParsedLine(
                    index = result.size,
                    text = trimmed,
                    isHeader = false,
                    headerName = currentHeaderName,
                    relativeTimeMs = readableLineIndex * lineDurationMs,
                    durationMs = lineDurationMs
                )
            )
            readableLineIndex++
        }
    }
    return result
}

fun parseCajonTipsBySection(tipsText: String?): Map<String, String> {
    if (tipsText.isNullOrBlank()) return emptyMap()
    val sectionsMap = mutableMapOf<String, String>()
    
    val lines = tipsText.split("\n")
    var currentSection: String? = null
    val currentContent = StringBuilder()

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) continue

        if (trimmed.startsWith("[") && trimmed.contains("]")) {
            if (currentSection != null) {
                sectionsMap[currentSection] = currentContent.toString().trim()
                currentContent.clear()
            }
            currentSection = trimmed.replace("[", "").replace("]", "").trim()
        } else if (trimmed.contains(":") && (
            trimmed.startsWith("בית") || trimmed.startsWith("פזמון") || 
            trimmed.startsWith("פתיחה") || trimmed.startsWith("מעבר") || 
            trimmed.startsWith("Verse") || trimmed.startsWith("Chorus") || 
            trimmed.startsWith("Intro") || trimmed.startsWith("Bridge") ||
            trimmed.startsWith("סולו") || trimmed.startsWith("סיום") || trimmed.startsWith("Outro")
        )) {
            if (currentSection != null) {
                sectionsMap[currentSection] = currentContent.toString().trim()
                currentContent.clear()
            }
            val parts = trimmed.split(":", limit = 2)
            if (parts.isNotEmpty()) {
                currentSection = parts[0].trim().replace("[", "").replace("]", "")
                if (parts.size >= 2) {
                    currentContent.append(parts[1].trim())
                }
            }
        } else {
            if (currentSection == null) {
                currentSection = "כללי"
            }
            if (currentContent.isNotEmpty()) {
                currentContent.append(" ")
            }
            currentContent.append(trimmed)
        }
    }
    if (currentSection != null) {
        sectionsMap[currentSection] = currentContent.toString().trim()
    }
    return sectionsMap
}

fun getTipForSectionHeader(sectionHeader: String?, parsedTips: Map<String, String>): String? {
    if (sectionHeader == null) return null
    parsedTips[sectionHeader]?.let { return it }
    
    val normHeader = sectionHeader.lowercase().replace(Regex("[0-9]"), "").trim()
    for ((key, value) in parsedTips) {
         val normKey = key.lowercase().replace(Regex("[0-9]"), "").trim()
         if (normKey == normHeader || normHeader.contains(normKey) || normKey.contains(normHeader)) {
             return value
         }
         if (normHeader.contains("בית") && normKey.contains("בית")) return value
         if (normHeader.contains("פזמון") && normKey.contains("פזמון")) return value
         if (normHeader.contains("chorus") && normKey.contains("chorus")) return value
         if (normHeader.contains("verse") && normKey.contains("verse")) return value
    }
    return null
}

fun getFallbackTipForSection(sectionHeader: String?): String {
    if (sectionHeader == null) return "שמירה על קצב יציב והקשבה למנגינה."
    val norm = sectionHeader.lowercase()
    return when {
        norm.contains("פזמון") || norm.contains("chorus") -> 
            "🔊 פזמון: הרמת אנרגיה! סלאפ (Slap) חזק וסקסי בפינות ב-2 ו-4, בס (Bass) דומיננטי ב-1 ו-3."
        norm.contains("בית") || norm.contains("verse") -> 
            "🔉 בית: ליווי רך ומאופק. דגש על בסים עגולים במרכז הקחון בקצב קבוע, סלאפ חלש רק להדגשת הגרוב בשורה."
        norm.contains("פתיחה") || norm.contains("intro") -> 
            "🎶 פתיחה: כניסה עדינה והדרגתית. זיהוי מקצב הבסיס והתאמה לכלי המלודיה (גיטרה/פסנתר)."
        norm.contains("מעבר") || norm.contains("bridge") || norm.contains("solo") || norm.contains("סולו") -> 
            "⚡ מעבר / סולו: מעבר (Fill) קצבי קצר בפינות הקחון, כניסה מודגשת חזרה אל תוך קצב השיר הבא."
        norm.contains("סיום") || norm.contains("outro") -> 
            "🛑 סיום: האטה הדרגתית של המקצב (Ritardando) וסיום במכה אחת חזקה וסמכותית במרכז הקחון."
        else -> 
            "🥁 שמירה על גרוב קבוע שתואם את אופי הקטע: $sectionHeader."
    }
}

@Composable
fun CajonPrompterApp(viewModel: SetlistViewModel) {
    val navController = rememberNavController()
    val isDark by viewModel.isDarkMode.collectAsState()

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        typography = MaterialTheme.typography
    ) {
        // Force the app's top hierarchy layout direct to RTL since the primary UI is entirely Hebrew!
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 8.dp
                    ) {
                        val navBackStackEntry by navController.currentBackStackEntryAsState()
                        val currentRoute = navBackStackEntry?.destination?.route

                        NavigationBarItem(
                            icon = { Icon(Icons.Default.List, contentDescription = "סטליסט") },
                            label = { Text("סטליסט") },
                            selected = currentRoute == Screen.Setlist.route,
                            onClick = {
                                navController.navigate(Screen.Setlist.route) {
                                    popUpTo(navController.graph.startDestinationId)
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.testTag("nav_setlist")
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.PlayArrow, contentDescription = "הופעה") },
                            label = { Text("הופעה") },
                            selected = currentRoute == Screen.GigShow.route,
                            onClick = {
                                navController.navigate(Screen.GigShow.route) {
                                    popUpTo(navController.graph.startDestinationId)
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.testTag("nav_gig")
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.Refresh, contentDescription = "מטרונום") },
                            label = { Text("מטרונום") },
                            selected = currentRoute == Screen.Metronome.route,
                            onClick = {
                                navController.navigate(Screen.Metronome.route) {
                                    popUpTo(navController.graph.startDestinationId)
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.testTag("nav_metronome")
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.Settings, contentDescription = "הגדרות") },
                            label = { Text("הגדרות") },
                            selected = currentRoute == Screen.Settings.route,
                            onClick = {
                                navController.navigate(Screen.Settings.route) {
                                    popUpTo(navController.graph.startDestinationId)
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.testTag("nav_settings")
                        )
                    }
                }
            ) { paddingValues ->
                NavHost(
                    navController = navController,
                    startDestination = Screen.Setlist.route,
                    modifier = Modifier.padding(paddingValues)
                ) {
                    composable(Screen.Setlist.route) {
                        SetlistScreen(viewModel, navController)
                    }
                    composable(Screen.GigShow.route) {
                        GigShowScreen(viewModel, navController)
                    }
                    composable(Screen.Metronome.route) {
                        StandaloneMetronomeScreen(viewModel)
                    }
                    composable(Screen.Settings.route) {
                        SettingsScreen(viewModel)
                    }
                    composable(
                        route = Screen.SongDetail.route,
                        arguments = listOf(navArgument("songId") { type = NavType.IntType })
                    ) { backStackEntry ->
                        val songId = backStackEntry.arguments?.getInt("songId") ?: 0
                        LyricsViewerScreen(songId, viewModel, navController)
                    }
                }
            }
        }
    }
}

@Composable
fun SetlistScreen(viewModel: SetlistViewModel, navController: NavController) {
    val context = LocalContext.current
    val mainSongs by viewModel.mainSetlist.collectAsState()
    val webSongs by viewModel.webCatalog.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val filterChip by viewModel.selectedFilter.collectAsState()

    val standsWaitingForDbPopulation by viewModel.isLoading.collectAsState()

    // Tab state: 0 = Main Setlist, 1 = Web Songs
    var tabIndex by remember { mutableStateOf(0) }

    if (standsWaitingForDbPopulation) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "מפלטר ומאכלס שירים לקחון...",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Medium,
                    fontSize = 18.sp
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp)
    ) {
        // App Title
        Text(
            text = "קחון פרומפטר 🥁",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Custom Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.updateSearchQuery(it) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_bar"),
            placeholder = { Text("חפש שיר או אמן...", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = "נקה")
                    }
                }
            },
            shape = RoundedCornerShape(12.dp),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Decades / Genre Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("All" to "הכל", "60s" to "שנות ה-60", "90s" to "שנות ה-90", "Israeli" to "ישראלי").forEach { (key, label) ->
                val isSelected = filterChip == key
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.selectFilter(key) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("filter_chip_$key")
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Tabs to isolate main setlist songs and web catalogue
        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("הסטליסט הראשי שלי", fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("tab_main")
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { tabIndex = 1 },
                text = { Text("שירים מהרשת", fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("tab_web")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Filter actual list
        val rawSongsList = if (tabIndex == 0) mainSongs else webSongs
        val filteredList = rawSongsList.filter { s ->
            val queryMatch = s.title.contains(searchQuery, ignoreCase = true) || s.artist.contains(searchQuery, ignoreCase = true)
            val chipMatch = when (filterChip) {
                "60s" -> s.tags.contains("60s", ignoreCase = true)
                "90s" -> s.tags.contains("90s", ignoreCase = true)
                "Israeli" -> s.tags.contains("Israeli", ignoreCase = true)
                else -> true
            }
            queryMatch && chipMatch
        }

        // Render Lists
        if (filteredList.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredList) { song ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { navController.navigate(Screen.SongDetail.createRoute(song.id)) }
                            .testTag("song_card_${song.id}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = song.artist,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                                RoundedCornerShape(4.dp)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            "${song.bpm} BPM",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                                RoundedCornerShape(4.dp)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            song.tags,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                            // Quick button to add to active Gig/Show
                            IconButton(
                                onClick = {
                                    viewModel.addSongToGig(song.id)
                                    Toast.makeText(context, "השיר נוסף להופעה!", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("add_to_gig_btn_${song.id}")
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "הוסף להופעה",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Render beautiful Gemini AI Prompt Search Card if 0 local results found
            val aiSearchResult by viewModel.aiSearchResult.collectAsState()
            val isAiSearching by viewModel.isAiSearching.collectAsState()
            val aiSearchError by viewModel.aiSearchError.collectAsState()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_search_prompt_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "השיר לא נמצא בספרייה המקומית",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "רוצה שנריץ חיפוש מורחב ברשת, כולל פענוח מילים, קביעת קצב ופיתוח טיפים לקחון באמצעות AI?",
                                textAlign = TextAlign.Center,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { viewModel.performAiSearch(searchQuery, null) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("trigger_ai_search_btn"),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("חיפוש באינטרנט באמצעות AI 🚀", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // AI Searching Spinner
                if (isAiSearching) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "Gemini מחפש את המילים ומפתח עבורך מקצב קחון תואם...",
                                    textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }

                // AI Search Output Preview Card
                if (aiSearchResult != null) {
                    val result = aiSearchResult!!
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp)
                                .testTag("ai_result_preview_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    "תוצאת חיפוש AI מוכנה לקליטה! 🔥",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                                Text("שם השיר: ${result.title}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("מבצע: ${result.artist}", fontSize = 14.sp)
                                Text("קצב מוערך: ${result.bpm} BPM", fontSize = 14.sp)
                                Text("תגים: ${result.tags}", fontSize = 14.sp)

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("טיפים לנגינה (קחון):", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = result.cajonTips,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                                )

                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = {
                                        viewModel.addAiSongToWebCatalog(result)
                                        Toast.makeText(context, "השיר נוסף בהצלחה ל'שירים מהרשת'!", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("save_ai_song_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("הוסף לסטליסט שלי (+)", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // AI API Call Error Notice
                if (aiSearchError != null) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp)
                                .testTag("ai_search_error_card"),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "שגיאה בהפעלת ה-AI:",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    aiSearchError!!,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LyricsViewerScreen(songId: Int, viewModel: SetlistViewModel, navController: NavController) {
    val context = LocalContext.current
    val songFlow = remember(songId) { viewModel.getSongByIdFlow(songId) }.collectAsState(initial = null as Song?)
    val song = songFlow.value ?: return

    val isPlayingMetronome by viewModel.isMetronomeRunning.collectAsState()
    val currentBpm by viewModel.metronomeBpm.collectAsState()
    val metronomeBeat by viewModel.currentBeat.collectAsState()
    val metronomeMeasure by viewModel.currentMeasure.collectAsState()
    val isPulse by viewModel.isBeatPulse.collectAsState()

    // Screen View customization states
    var isPlayingPrompter by remember { mutableStateOf(false) }
    var speedFactor by remember { mutableStateOf(1.0f) }
    var currentFontSize by remember { mutableStateOf(24f) } // Default easy to read from distance
    var isPracticeMode by remember { mutableStateOf(false) }

    // Gig show sequential flow context
    val currentShowList by viewModel.gigSongs.collectAsState()

    // Lyrics Timer state
    var activeLineIndex by remember { mutableStateOf(0) }

    val parsedLines = remember(song.lyrics, song.bpm) { parseLyrics(song.lyrics, song.bpm) }
    val sectionsTips = remember(song.cajonTips) { parseCajonTipsBySection(song.cajonTips) }

    // Track active looped block/section
    var loopSectionSelected by remember { mutableStateOf<String?>(null) }

    // Trigger reactive, highly lightweight delays when playing to advance active lines
    LaunchedEffect(isPlayingPrompter, activeLineIndex, speedFactor, loopSectionSelected) {
        if (isPlayingPrompter) {
            val currentLine = parsedLines.getOrNull(activeLineIndex)
            if (currentLine != null) {
                // If Looper is active and current line corresponds to a section after the selected loop, snap back to beginning of section
                if (loopSectionSelected != null) {
                    val sectionLines = parsedLines.filter { it.headerName == loopSectionSelected && !it.isHeader }
                    if (sectionLines.isNotEmpty()) {
                        val firstSectionLine = sectionLines.first()
                        val lastSectionLine = sectionLines.last()
                        if (currentLine.index > lastSectionLine.index || currentLine.index < firstSectionLine.index) {
                            activeLineIndex = firstSectionLine.index
                            return@LaunchedEffect
                        }
                    }
                }

                val lineDuration = if (currentLine.durationMs > 0) currentLine.durationMs else 3000L
                val waitTime = (lineDuration / speedFactor).toLong().coerceAtLeast(50L)
                delay(waitTime)

                // Advance to next line
                if (activeLineIndex + 1 < parsedLines.size) {
                    val nextLine = parsedLines[activeLineIndex + 1]
                    if (loopSectionSelected != null) {
                        val sectionLines = parsedLines.filter { it.headerName == loopSectionSelected && !it.isHeader }
                        if (sectionLines.isNotEmpty()) {
                            val lastSectionLine = sectionLines.last()
                            if (nextLine.index > lastSectionLine.index) {
                                activeLineIndex = sectionLines.first().index
                                return@LaunchedEffect
                            }
                        }
                    }
                    activeLineIndex++
                } else {
                    if (loopSectionSelected != null) {
                        val sectionLines = parsedLines.filter { it.headerName == loopSectionSelected && !it.isHeader }
                        if (sectionLines.isNotEmpty()) {
                            activeLineIndex = sectionLines.first().index
                        } else {
                            isPlayingPrompter = false
                        }
                    } else {
                        isPlayingPrompter = false
                    }
                }
            }
        }
    }

    // Scroll state for autoscrolling
    val scrollState = rememberScrollState()

    // Cooperative Programmatic scrolling trigger with MutatePriority
    LaunchedEffect(activeLineIndex) {
        if (isPlayingPrompter && scrollState.maxValue > 0) {
            try {
                val progress = if (parsedLines.isNotEmpty()) activeLineIndex.toFloat() / parsedLines.size else 0f
                val targetOffset = (progress * scrollState.maxValue).toInt()
                scrollState.animateScrollTo(targetOffset)
            } catch (e: Exception) {
                // Programmatic scroll interrupted gracefully if user touches or drags the screen!
            }
        }
    }

    // Record audio permissions launcher
    val recLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            try {
                viewModel.startRecording(song.id)
                Toast.makeText(context, "ההקלטה הופעלה!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "שגיאה ביצירת המקליט: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(context, "אין אישור מיקרופון. לא ניתן להקליט.", Toast.LENGTH_LONG).show()
        }
    }

    // Setup UI Direction reacting automatically to song alignment properties
    val isHeb = remember(song.lyrics) { isTextHebrew(song.lyrics) }
    val direction = if (isHeb) LayoutDirection.Rtl else LayoutDirection.Ltr
    val textAlignment = if (isHeb) TextAlign.Right else TextAlign.Left

    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(
                        if (isHeb) Icons.Default.ArrowBack else Icons.Default.ArrowBack, // simple mirror
                        contentDescription = " חזור"
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(song.title, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
                // Toggle Practice Mode collapsed switch
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("אימון", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Switch(
                        checked = isPracticeMode,
                        onCheckedChange = { isPracticeMode = it },
                        modifier = Modifier.scale(0.8f).testTag("practice_toggle")
                    )
                }
            }

            HorizontalDivider()

            // Main Scrolling content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // 1. STAGE NOTES (הערות במה) Text highlighting box fixed at the top of scroll view
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("stage_notes_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("הערות במה לזמר-קחוניסט", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                            }
                            // Inline editable prompt
                            var showEditDialog by remember { mutableStateOf(false) }
                            IconButton(onClick = { showEditDialog = true }, modifier = Modifier.size(24.dp).testTag("edit_stage_notes")) {
                                Icon(Icons.Default.Edit, contentDescription = "ערוך הערות", modifier = Modifier.size(16.dp))
                            }

                            if (showEditDialog) {
                                var editNotesText by remember { mutableStateOf(song.stageNotes ?: "") }
                                AlertDialog(
                                    onDismissRequest = { showEditDialog = false },
                                    title = { Text("ערוך הערות במה", textAlign = TextAlign.Right) },
                                    text = {
                                        OutlinedTextField(
                                            value = editNotesText,
                                            onValueChange = { editNotesText = it },
                                            modifier = Modifier.fillMaxWidth().testTag("edit_notes_input"),
                                            placeholder = { Text("למשל: לדבר עם הקהל, סולו קחון קצר...") }
                                        )
                                    },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            viewModel.updateStageNotes(song.id, editNotesText)
                                            showEditDialog = false
                                        }) { Text("שמור") }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showEditDialog = false }) { Text("ביטול") }
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = song.stageNotes?.ifBlank { "אין הערות במה להצגה. הקש על סמל העיפרון להוספה מהירה." }
                                ?: "אין הערות במה להצגה. הקש על סמל העיפרון להוספה מהירה.",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // 2. Collapse-ready Cajon Tips highlight box
                var showPromoTips by remember { mutableStateOf(false) }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("cajon_tips_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPromoTips = !showPromoTips },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("💡 טיפים קצביים לקחון בשיר זה", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                if (isPlayingPrompter) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                                    )
                                }
                            }
                            Icon(
                                if (showPromoTips) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null
                            )
                        }

                        // Real-time active section tip display
                        val activeLine = parsedLines.getOrNull(activeLineIndex)
                        val activeSec = activeLine?.headerName
                        val currentTip = remember(sectionsTips, activeSec) {
                            if (activeSec != null) {
                                getTipForSectionHeader(activeSec, sectionsTips) ?: getFallbackTipForSection(activeSec)
                            } else {
                                song.cajonTips?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "שמירה על קצב יציב ומאופק"
                            }
                        }

                        if (isPlayingPrompter) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "מקטע נוכחי פעיל [${activeSec ?: "כללי"}]:",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = currentTip,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (showPromoTips) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = song.cajonTips ?: "אין טיפים מוגדרים לשיר זה. הוסף שיר מהרשת באמצעות AI לקבלת הנחיות גרוב מלאות לעור המקל והקחון.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                            )
                        }
                    }
                }

                // 3. COLLAPSED REHEARSAL CASSETTE / PRACTICE RECORDER
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .testTag("recorder_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    val recordState by viewModel.recordingState.collectAsState()
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(if (recordState is SetlistViewModel.RecordingStatus.Recording) Color.Red else Color.Gray, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("הקלטת סשן אימון קולי ומקצב 🎙️", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }

                            // Trigger Recording buttons
                            when (recordState) {
                                is SetlistViewModel.RecordingStatus.Idle -> {
                                    Button(
                                        onClick = {
                                            recLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.Red),
                                        modifier = Modifier.testTag("record_start_btn")
                                    ) {
                                        Text("הקלט 🔴", fontSize = 11.sp, color = Color.White)
                                    }
                                }
                                is SetlistViewModel.RecordingStatus.Recording -> {
                                    Button(
                                        onClick = { viewModel.stopRecording(song.id) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray),
                                        modifier = Modifier.testTag("record_stop_btn")
                                    ) {
                                        Text("עצור הקלטה ⏹️", fontSize = 11.sp, color = Color.White)
                                    }
                                }
                                is SetlistViewModel.RecordingStatus.Playing -> {
                                    Button(
                                        onClick = { viewModel.stopPlaying() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray),
                                        modifier = Modifier.testTag("recording_stop_playing_btn")
                                    ) {
                                        Text("עצור חזרה ⏹", fontSize = 11.sp, color = Color.White)
                                    }
                                }
                            }
                        }

                        // Play local recorded file path if bound
                        if (song.recordingPath != null && File(song.recordingPath).exists()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (recordState is SetlistViewModel.RecordingStatus.Playing) {
                                                viewModel.stopPlaying()
                                            } else {
                                                viewModel.playRecording(song.recordingPath)
                                            }
                                        },
                                        modifier = Modifier.testTag("play_rehearsal_btn")
                                    ) {
                                        Icon(
                                            if (recordState is SetlistViewModel.RecordingStatus.Playing) Icons.Default.Close else Icons.Default.PlayArrow,
                                            contentDescription = "נגן הקלטה",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("סשן אימון שמור בספרייה", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }

                                IconButton(
                                    onClick = { viewModel.deleteRecording(song.id) },
                                    modifier = Modifier.testTag("delete_rehearsal_btn")
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "מחק הקלטה",
                                        tint = Color.Red.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. PRACTICE MODE CONTROL BOARD (Contains physical metronome, visual pulse, looper choices)
                AnimatedVisibility(
                    visible = isPracticeMode,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                            .testTag("practice_panel"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("מצב אימון: ליווי מטרונום ולופר 🛠️", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                            // BPM adjustments row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("קצב: $currentBpm BPM", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("פעימה: תיבה $metronomeMeasure, רבע $metronomeBeat", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(onClick = { viewModel.modifyBpm(-5) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text("-5", fontSize = 12.sp) }
                                    Button(onClick = { viewModel.modifyBpm(-1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text("-1", fontSize = 12.sp) }
                                    Button(onClick = { viewModel.modifyBpm(1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text("+1", fontSize = 12.sp) }
                                    Button(onClick = { viewModel.modifyBpm(5) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(38.dp)) { Text("+5", fontSize = 12.sp) }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Audio Tick Toggle and visual beat pulse circle animations
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Button(
                                        onClick = { viewModel.toggleMetronome() },
                                        modifier = Modifier.testTag("metronome_tick_toggle"),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isPlayingMetronome) Color.Red else MaterialTheme.colorScheme.primary
                                        )
                                    ) {
                                        Text(if (isPlayingMetronome) "כבה מטרונום" else "הפעל מטרונום", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }

                                // Visual Pulse Indicator Circle & Blink Row
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Blinking LED dots (1-4)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        (1..4).forEach { index ->
                                            val active = metronomeBeat == index && isPlayingMetronome
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .background(
                                                        color = if (active) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                                        shape = CircleShape
                                                    )
                                                    .border(0.5.dp, Color.LightGray, CircleShape)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    // Pulse Expanding Target Indicator
                                    val pulseScale by animateFloatAsState(
                                        targetValue = if (isPulse) 1.5f else 1.0f,
                                        animationSpec = tween(durationMillis = 80, easing = LinearEasing),
                                        label = "pulseAnimation"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .scale(pulseScale)
                                            .background(
                                                color = if (isPlayingMetronome && metronomeBeat == 1) Color.Red else MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                                                shape = CircleShape
                                            )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // 4.2 STRUCTURE LOOPER - Extract bracket headers e.g. [Verse 1], [Chorus]
                            val sections = remember(parsedLines) {
                                parsedLines.filter { it.isHeader && it.headerName != null }.map { it.headerName!! }.distinct()
                            }
                            if (sections.isNotEmpty()) {
                                Text("לופר מקטעים (חזור בלופ על סולו או פזמון):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // "None" option
                                    FilterChip(
                                        selected = loopSectionSelected == null,
                                        onClick = { loopSectionSelected = null },
                                        label = { Text("ללא לולאה") },
                                        modifier = Modifier.testTag("looper_none")
                                    )
                                    sections.forEach { sect ->
                                        val isCurrentSectLooped = loopSectionSelected == sect
                                        FilterChip(
                                            selected = isCurrentSectLooped,
                                            onClick = {
                                                loopSectionSelected = sect
                                                // Jump timing to start of section immediately!
                                                val startLine = parsedLines.firstOrNull { it.headerName == sect && !it.isHeader }
                                                if (startLine != null) {
                                                    activeLineIndex = startLine.index
                                                }
                                            },
                                            label = { Text("לופ: $sect") },
                                            modifier = Modifier.testTag("looper_sect_$sect")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. THE SCROLLING LYRICS BODY RENDERING
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isHeb) Alignment.End else Alignment.Start
                ) {
                    parsedLines.forEach { line ->
                        if (line.isHeader) {
                            Text(
                                text = line.text,
                                fontSize = (currentFontSize * 0.8f).sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .padding(vertical = 12.dp)
                                    .fillMaxWidth(),
                                textAlign = textAlignment
                            )
                        } else {
                            val isActive = activeLineIndex == line.index
                            val dynamicLineStyle = if (isActive) {
                                TextStyle(
                                    fontSize = currentFontSize.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary, // Vibrant golden gold accent
                                    shadow = Shadow(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                        blurRadius = 12f
                                    )
                                )
                            } else {
                                TextStyle(
                                    fontSize = (currentFontSize * 0.85f).sp,
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) // High contrast gray fade
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // Tap Lyric Line to warp timeline
                                        activeLineIndex = line.index
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = if (isHeb) Alignment.End else Alignment.Start
                            ) {
                                Text(
                                    text = line.text,
                                    style = dynamicLineStyle,
                                    textAlign = textAlignment,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                AnimatedVisibility(
                                    visible = isActive,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    val sectionName = line.headerName ?: "כללי"
                                    val activeTip = remember(sectionsTips, sectionName) {
                                        getTipForSectionHeader(sectionName, sectionsTips) ?: getFallbackTipForSection(sectionName)
                                    }

                                    Row(
                                        modifier = Modifier
                                            .padding(top = 10.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.PlayArrow,
                                            contentDescription = "קחון",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = activeTip,
                                            fontSize = (currentFontSize * 0.58f).sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = textAlignment,
                                            style = TextStyle(
                                                shadow = Shadow(
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                                    blurRadius = 6f
                                                )
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. GIG FLOW AUTO-ADVANCE NEXT SONG CRITICAL BOX
                // Show if we are near or past final lyric lines
                val lastLines = parsedLines.filter { !it.isHeader }
                val isAtEnd = lastLines.isNotEmpty() && (activeLineIndex >= lastLines.last().index)

                if (isAtEnd) {
                    Spacer(modifier = Modifier.height(28.dp))
                    
                    // Look up next song in gig list
                    val currentSongIdxInShow = currentShowList.indexOfFirst { it.songId == song.id }
                    if (currentSongIdxInShow != -1 && currentSongIdxInShow < currentShowList.lastIndex) {
                        val nextShowSongDetails = currentShowList[currentSongIdxInShow + 1]

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // Stop any recorders or metronomes
                                    viewModel.stopMetronome()
                                    viewModel.stopPlaying()
                                    // Route to next gig stage item!
                                    navController.navigate(Screen.SongDetail.createRoute(nextShowSongDetails.songId)) {
                                        popUpTo(Screen.SongDetail.route) { inclusive = true }
                                    }
                                }
                                .testTag("auto_advance_next_song_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "🎉 עבור לשיר הבא בסטליסט המופע!",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "${nextShowSongDetails.title} - מאת ${nextShowSongDetails.artist}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = Color.Black.copy(alpha = 0.8f)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("הקש לטעינה מהירה בקצב ${nextShowSongDetails.bpm} BPM 🎺", fontSize = 13.sp, color = Color.Black, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else {
                        // End of setlist card
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("end_of_setlist_card"),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(16.dp)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("קחון פרומפטר: סוף השיר! 🥁", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("העבודה ורמת הקצב שלך היו מדהימות.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(40.dp))
                }
            }

            // Fixed Controls Panel at the bottom of the lyrics screen
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Timeline and Speed factor slider row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "מהירות: ${((speedFactor * 10).toInt() / 10.0)}x",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Slider(
                            value = speedFactor,
                            onValueChange = { speedFactor = it },
                            valueRange = 0.5f..2.0f,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                                .testTag("speed_slider")
                        )
                        // Font controls A- / A+
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { currentFontSize = (currentFontSize - 2f).coerceAtLeast(16f) }, modifier = Modifier.size(32.dp).testTag("font_dec")) {
                                Text("A-", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { currentFontSize = (currentFontSize + 2f).coerceAtMost(48f) }, modifier = Modifier.size(32.dp).testTag("font_inc")) {
                                Text("A+", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Buttons toolbar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                isPlayingPrompter = !isPlayingPrompter
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPlayingPrompter) Color.Red else MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("playback_toggle_btn")
                        ) {
                            Icon(
                                if (isPlayingPrompter) Icons.Default.Close else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = if (isPlayingPrompter) Color.White else Color.Black
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (isPlayingPrompter) "עצור גלילה" else "נגן לפרומפטר",
                                fontWeight = FontWeight.Bold,
                                color = if (isPlayingPrompter) Color.White else Color.Black,
                                fontSize = 12.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        OutlinedButton(
                            onClick = {
                                activeLineIndex = 0
                                isPlayingPrompter = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("reset_to_top_btn")
                        ) {
                            Text("חזור להתחלה ↩️", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GigShowScreen(viewModel: SetlistViewModel, navController: NavController) {
    val context = LocalContext.current
    val gigList by viewModel.gigSongs.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp)
    ) {
        // Title
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "סדר שירים להופעה 🎤",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            if (gigList.isNotEmpty()) {
                TextButton(onClick = { viewModel.clearGigShow() }, modifier = Modifier.testTag("clear_gig_btn")) {
                    Text("נקה הכל ❌", color = Color.Red, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "קבע את סדר הביצוע על הבמה. לאחר סיום שיר, הפרומפטר יציע אוטומטית לעבור לשיר הבא בסדר שקבעת.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )

        Spacer(modifier = Modifier.height(14.dp))

        if (gigList.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(gigList) { index, item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gig_card_${item.showSongId}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Order Index Display number box
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    (index + 1).toString(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            // Details
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable {
                                        navController.navigate(Screen.SongDetail.createRoute(item.songId))
                                    }
                                )
                                Text(
                                    item.artist,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )
                                Text(
                                    "${item.bpm} BPM | ${item.tags}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            // Dynamic Pre-Performance Position Swap controls (Up / Down)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                // Up button (shifts item up in order)
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val list = gigList.toMutableList()
                                            // Swap positions
                                            val temp = list[index]
                                            list[index] = list[index - 1]
                                            list[index - 1] = temp
                                            viewModel.reorderGigShow(list)
                                        }
                                    },
                                    enabled = index > 0,
                                    modifier = Modifier.size(28.dp).testTag("swap_up_$index")
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = "הזז למעלה"
                                    )
                                }

                                // Down button
                                IconButton(
                                    onClick = {
                                        if (index < gigList.lastIndex) {
                                            val list = gigList.toMutableList()
                                            val temp = list[index]
                                            list[index] = list[index + 1]
                                            list[index + 1] = temp
                                            viewModel.reorderGigShow(list)
                                        }
                                    },
                                    enabled = index < gigList.lastIndex,
                                    modifier = Modifier.size(28.dp).testTag("swap_down_$index")
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "הזז למטה"
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                // Remove button
                                IconButton(
                                    onClick = { viewModel.removeSongFromGig(item.showSongId) },
                                    modifier = Modifier.size(28.dp).testTag("delete_gig_item_${item.showSongId}")
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "הסר",
                                        tint = Color.Red.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Empty State
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 60.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                        modifier = Modifier.size(60.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        "הסטליסט הראשי להופעה כרגע ריק!",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "חזור לטאב 'סטליסט' והקש על כפתור (+) ליד כל שיר כדי לבנות ליין-אפ מהיר לקבוצת המעורבבים שלך.",
                        textAlign = TextAlign.Center,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun StandaloneMetronomeScreen(viewModel: SetlistViewModel) {
    val isRunning by viewModel.isMetronomeRunning.collectAsState()
    val bpm by viewModel.metronomeBpm.collectAsState()
    val beat by viewModel.currentBeat.collectAsState()
    val measure by viewModel.currentMeasure.collectAsState()
    val isPulse by viewModel.isBeatPulse.collectAsState()

    // Animation scale for beautiful pulse
    val scalePulse by animateFloatAsState(
        targetValue = if (isPulse) 1.5f else 1.0f,
        animationSpec = tween(durationMillis = 80, easing = LinearEasing),
        label = "metronomePulseScale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "קבע מקצב חזרות חופשי 🥁",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            "מצוין לחימום טכני, תרגול פלס המכות ודיוק התיבות שלך בקחון.",
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
        )

        // Beat tracker display box
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(bottom = 20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("ספירת תיבות ופעימות", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "תיבה $measure — פעימה $beat",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Circular physical-looking flashing tempo indicator
        Box(
            modifier = Modifier
                .size(180.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape)
                .border(6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), CircleShape)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            // Heart-beat expanding core circle
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .scale(scalePulse)
                    .background(
                        color = if (isRunning && beat == 1) Color.Red else MaterialTheme.colorScheme.primary,
                        shape = CircleShape
                    )
            )

            // BPM display text on core top
            Text(
                text = "$bpm\nBPM",
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                color = if (isRunning && beat == 1) Color.White else Color.Black
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Multi-modal feedback LED row display (1-4)
        Row(
            modifier = Modifier.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (1..4).forEach { index ->
                val active = beat == index && isRunning
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(
                            color = if (active) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                            shape = CircleShape
                        )
                        .border(1.dp, Color.White, CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // BPM fine tuning slider
        Slider(
            value = bpm.toFloat(),
            onValueChange = { viewModel.setBpm(it.toInt()) },
            valueRange = 40f..220f,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .testTag("freeform_met_slider")
        )

        // Fine action buttons (-5 / -1 / +1 / +5)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 12.dp)
        ) {
            Button(onClick = { viewModel.modifyBpm(-5) }, modifier = Modifier.testTag("met_minus_5")) { Text("-5") }
            Button(onClick = { viewModel.modifyBpm(-1) }, modifier = Modifier.testTag("met_minus_1")) { Text("-1") }
            Button(onClick = { viewModel.modifyBpm(1) }, modifier = Modifier.testTag("met_plus_1")) { Text("+1") }
            Button(onClick = { viewModel.modifyBpm(5) }, modifier = Modifier.testTag("met_plus_5")) { Text("+5") }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Play Metronome Beep toggle button
        Button(
            onClick = { viewModel.toggleMetronome() },
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .height(48.dp)
                .testTag("freeform_met_trigger_btn")
        ) {
            Icon(if (isRunning) Icons.Default.Close else Icons.Default.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (isRunning) "עצור מקצב חזרה" else "הפעל סימולטור מקצב", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SettingsScreen(viewModel: SetlistViewModel) {
    val isDarkMode by viewModel.isDarkMode.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
    ) {
        Text(
            "הגדרות ביצוע במה 🛠️",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        HorizontalDivider()

        Spacer(modifier = Modifier.height(20.dp))

        // Dual Theme Selection Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "מצב במה כהה (Stage Mode) 🕶️",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "מצב אידיאלי להופעות חשוכות במועדונים או ברים, המונע סנוור וסינוור הקהל.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }

                Switch(
                    checked = isDarkMode,
                    onCheckedChange = { viewModel.toggleTheme() },
                    modifier = Modifier.testTag("stage_dark_mode_switch")
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Explanation card detailing themes
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("מידע על ערכות הנושא לקחון פרומפטר 🥁", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "• מצב כהה לשלב ('Stage Mode'): אופטימיזציה מקסימלית לבמות חשופות עם צבע זהב-ענבר קריא ורקע שחור עמוק.\n" +
                    "• מצב בהיר ('Natural Tones'): גווני חול ונייר אורגניים לחזרות בחדרי אימון בהירים ובאור יום מלא.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // App details credits
        Text(
            "קחון ומילים לפרומפטר — גירסה 5.0.0 (ייצור)",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
        )
    }
}
