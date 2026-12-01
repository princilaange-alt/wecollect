package com.example.util

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.AnnonceDestinataireEntity
import com.example.data.model.AnnonceEntity
import com.example.data.model.QuestionnaireEntity
import com.example.data.model.UserEntity
import com.example.data.sync.SyncService

/**
 * Shared persisted state between Foreground (SurveyViewModel / Realtime) and Background (WorkManager)
 * so new announcements and questionnaires trigger clean notifications exactly once without duplicates.
 */
object NotificationStateStore {

    private const val PREF_NAME = "wecollect_notif_state"
    private const val KEY_BASELINE_SEEDED = "baseline_seeded_v1"
    private const val KEY_NOTIFIED_ANNONCES = "notified_annonces_v1"
    private const val KEY_NOTIFIED_QUESTIONNAIRES = "notified_questionnaires_v1"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun isBaselineSeeded(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_BASELINE_SEEDED, false)
    }

    @Synchronized
    fun markBaselineSeeded(context: Context) {
        prefs(context).edit().putBoolean(KEY_BASELINE_SEEDED, true).apply()
    }

    @Synchronized
    fun seedBaseline(
        context: Context,
        annonceIds: Collection<String>,
        questionnaireIds: Collection<Long>
    ) {
        val p = prefs(context)
        val existingAnnonces = p.getStringSet(KEY_NOTIFIED_ANNONCES, emptySet())?.toMutableSet() ?: mutableSetOf()
        existingAnnonces.addAll(annonceIds)

        val existingQuests = p.getStringSet(KEY_NOTIFIED_QUESTIONNAIRES, emptySet())?.toMutableSet() ?: mutableSetOf()
        existingQuests.addAll(questionnaireIds.map { it.toString() })

        p.edit()
            .putStringSet(KEY_NOTIFIED_ANNONCES, existingAnnonces)
            .putStringSet(KEY_NOTIFIED_QUESTIONNAIRES, existingQuests)
            .putBoolean(KEY_BASELINE_SEEDED, true)
            .apply()
    }

    @Synchronized
    fun hasNotifiedAnnonce(context: Context, annonceId: String): Boolean {
        val set = prefs(context).getStringSet(KEY_NOTIFIED_ANNONCES, emptySet()) ?: emptySet()
        return set.contains(annonceId)
    }

    @Synchronized
    fun markAnnonceNotified(context: Context, annonceId: String) {
        val p = prefs(context)
        val set = p.getStringSet(KEY_NOTIFIED_ANNONCES, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (set.add(annonceId)) {
            p.edit().putStringSet(KEY_NOTIFIED_ANNONCES, set).apply()
        }
    }

    @Synchronized
    fun hasNotifiedQuestionnaire(context: Context, questionnaireId: Long): Boolean {
        val set = prefs(context).getStringSet(KEY_NOTIFIED_QUESTIONNAIRES, emptySet()) ?: emptySet()
        return set.contains(questionnaireId.toString())
    }

    @Synchronized
    fun markQuestionnaireNotified(context: Context, questionnaireId: Long) {
        val p = prefs(context)
        val set = p.getStringSet(KEY_NOTIFIED_QUESTIONNAIRES, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (set.add(questionnaireId.toString())) {
            p.edit().putStringSet(KEY_NOTIFIED_QUESTIONNAIRES, set).apply()
        }
    }

    @Synchronized
    fun unmarkQuestionnaire(context: Context, questionnaireId: Long) {
        val p = prefs(context)
        val set = p.getStringSet(KEY_NOTIFIED_QUESTIONNAIRES, emptySet())?.toMutableSet() ?: return
        if (set.remove(questionnaireId.toString())) {
            p.edit().putStringSet(KEY_NOTIFIED_QUESTIONNAIRES, set).apply()
        }
    }

    fun isAnnonceEligibleForNotification(
        annonce: AnnonceEntity,
        currentUser: UserEntity?,
        destinataires: List<AnnonceDestinataireEntity> = emptyList()
    ): Boolean {
        if (annonce.idAnnonce.startsWith("ann-default")) return false

        val st = annonce.statut.trim().lowercase()
        val isPublished = st.isBlank() || (
            !st.contains("brouill") &&
            !st.contains("draft") &&
            !st.contains("archiv") &&
            !st.contains("supprim") &&
            !st.contains("inact")
        )
        if (!isPublished) return false

        if (currentUser != null) {
            if (annonce.createdBy != null && annonce.createdBy == currentUser.idUser) {
                return false
            }
            val alreadyRead = destinataires.any {
                it.idAnnonce == annonce.idAnnonce &&
                it.idUser == currentUser.idUser &&
                it.statutLecture.equals("LU", ignoreCase = true)
            }
            if (alreadyRead) return false

            val cType = annonce.cibleType.trim().uppercase()
            val cVal = annonce.cibleValeur?.trim().orEmpty()
            if (cType == "REGION" && cVal.isNotBlank() && currentUser.region.isNotBlank()) {
                if (!currentUser.region.trim().equals(cVal, ignoreCase = true)) {
                    return false
                }
            } else if (cType == "ROLE" && cVal.isNotBlank()) {
                if (!currentUser.role.trim().equals(cVal, ignoreCase = true)) {
                    return false
                }
            } else if (cType == "INDIVIDUELS" && cVal.isNotBlank()) {
                val targetedViaDest = destinataires.any {
                    it.idAnnonce == annonce.idAnnonce && it.idUser == currentUser.idUser
                }
                val mentionsUser = cVal.contains(currentUser.idUser.toString()) ||
                    (currentUser.email.isNotBlank() && cVal.contains(currentUser.email, ignoreCase = true)) ||
                    (!currentUser.matricule.isNullOrBlank() && cVal.contains(currentUser.matricule, ignoreCase = true))
                if (!targetedViaDest && !mentionsUser) {
                    return false
                }
            }
        }
        return true
    }

    fun isQuestionnairePublished(q: QuestionnaireEntity): Boolean {
        return !SyncService.isDraftStatus(q.statut) && SyncService.isPublicStatus(q.statut)
    }
}
