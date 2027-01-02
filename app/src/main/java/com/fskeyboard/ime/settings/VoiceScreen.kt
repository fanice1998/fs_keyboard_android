package com.fskeyboard.ime.settings

import android.app.Activity
import android.view.View
import com.fskeyboard.ime.R
import com.fskeyboard.ime.voice.VoiceEars
import com.fskeyboard.ime.voice.VoiceEngine
import com.fskeyboard.ime.voice.VoiceModel
import com.fskeyboard.ime.voice.VoiceModelState
import com.fskeyboard.ime.voice.VoiceNet

/** Who listens while the user speaks, and the model of the offline one. */
internal class VoiceScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.VOICE, R.id.page_voice, onBack)
    private val model = VoiceModel.of(activity)
    private val rows = LinkedHashMap<VoiceEngine, SettingsPick>()
    private var refreshModel: () -> Unit = {}
    private val onModel: () -> Unit = { refreshModel() }

    init {
        view.section(R.string.voice_group_engine) {
            card {
                if (VoiceNet.available) {
                    rows[VoiceEngine.OWN] = pick(R.id.voice_engine_own_row, s(R.string.voice_engine_own), s(R.string.voice_engine_own_note)) { choose(VoiceEngine.OWN) }
                }
                rows[VoiceEngine.PHONE] = pick(R.id.voice_engine_phone_row, s(R.string.voice_engine_phone), s(R.string.voice_engine_phone_note)) { choose(VoiceEngine.PHONE) }
            }
            if (VoiceNet.available) note(R.string.voice_engine_english)
        }
        if (VoiceNet.available) {
            view.section(R.string.voice_group_model) {
                card { modelRow() }
                note(R.string.voice_model_source)
            }
        }
    }

    private fun choose(engine: VoiceEngine) {
        prefs.setVoiceEngine(engine)
        mark()
    }

    private fun mark() {
        val now = if (VoiceNet.available) prefs.voiceEngine() else VoiceEngine.PHONE
        for ((engine, row) in rows) row.chosen = engine == now
    }

    /** Only the button that can do something shows. */
    private fun SettingsCard.modelRow() {
        val get = SettingsKit.textButton(activity, R.id.voice_model_get, s(R.string.handwriting_download))
        val cancel = SettingsKit.textButton(activity, R.id.voice_model_cancel, s(R.string.voice_cancel))
        val delete = SettingsKit.textButton(activity, R.id.voice_model_delete, s(R.string.handwriting_delete), danger = true)
        val status = action(R.string.voice_model_name, R.id.voice_model_status, get, cancel, delete)
        get.contentDescription = s(R.string.handwriting_download_of, s(R.string.voice_model_name))
        delete.contentDescription = s(R.string.handwriting_delete_of, s(R.string.voice_model_name))
        get.setOnClickListener { model.download() }
        cancel.setOnClickListener { model.cancel() }
        delete.setOnClickListener {
            model.delete()
            VoiceEars.shared.release()
        }
        refreshModel = {
            val state = model.state
            status.text = when (state) {
                is VoiceModelState.Coming -> s(R.string.voice_model_coming, state.percent)
                VoiceModelState.Failed -> s(R.string.voice_model_failed)
                VoiceModelState.Missing -> s(R.string.voice_model_status_missing, model.downloadMegabytes)
                VoiceModelState.Ready -> s(R.string.voice_model_status_ready, model.sizeMegabytes)
            }
            get.visibility = if (state == VoiceModelState.Missing || state == VoiceModelState.Failed) View.VISIBLE else View.GONE
            cancel.visibility = if (state is VoiceModelState.Coming) View.VISIBLE else View.GONE
            delete.visibility = if (state == VoiceModelState.Ready) View.VISIBLE else View.GONE
        }
    }

    override fun onShown() {
        mark()
        refreshModel()
        model.watch(onModel)
    }

    override fun onHidden() = model.unwatch(onModel)

    override fun release() = model.unwatch(onModel)
}
