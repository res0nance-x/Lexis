package r3.lexis

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import r3.lexis.ui.LexisScreen
import r3.lexis.ui.LexisViewModel
import r3.lexis.ui.theme.LexisTheme
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private val viewModel: LexisViewModel by viewModels()
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tts = TextToSpeech(this, this)

        setContent {
            val state by viewModel.uiState.collectAsState()

            BackHandler(enabled = state.backStack.isNotEmpty()) {
                viewModel.onNavigateBack()
            }

            LexisTheme {
                LexisScreen(
                    state = state,
                    onQueryChange = viewModel::onQueryChange,
                    onClearQuery = viewModel::onClearQuery,
                    onSubmitSearch = viewModel::onSubmitSearch,
                    onSelectWord = { viewModel.onSelectWord(it) },
                    onNavigateBack = { viewModel.onNavigateBack() },
                    onToggleScrabbleOnly = viewModel::onToggleScrabbleOnly,
                    onSelectSearchMode = viewModel::onSelectSearchMode,
                    onToggleDefinitionExpanded = viewModel::onToggleDefinitionExpanded,
                    onSelectVariant = viewModel::onSelectVariant,
                    onToggleBookmark = viewModel::onToggleBookmark,
                    onClearRecent = viewModel::onClearRecent,
                    onRandomWord = viewModel::onRandomWord,
                    onSpeak = ::speakWord,
                    onLoadMoreResults = viewModel::onLoadMoreResults
                )
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun speakWord(word: String) {
        if (ttsReady) {
            tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "lexis_word")
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
