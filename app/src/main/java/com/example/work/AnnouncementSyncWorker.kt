package com.example.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.db.AppDatabase
import com.example.data.model.NotificationEntity
import com.example.data.repository.SurveyRepository
import com.example.data.session.UserSessionManager
import com.example.data.sync.SyncService
import com.example.util.AndroidNotificationHelper
import com.example.util.NotificationStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AnnouncementSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getDatabase(applicationContext)
            val surveyDao = db.surveyDao()
            val repository = SurveyRepository(surveyDao, applicationContext)
            val syncService = SyncService(repository)
            val sessionManager = UserSessionManager(applicationContext)

            val sessionUser = sessionManager.getSession()
                ?: sessionManager.getSavedAccounts().firstOrNull()
            val enqueteurId = if (sessionUser != null && !sessionUser.role.equals("ADMIN", ignoreCase = true)) {
                sessionUser.idUser
            } else null
            val userRole = sessionUser?.role

            // 1. Seed baseline from existing local records if not yet initialized
            val preAnnonces = surveyDao.getAllAnnoncesList()
            val prePublishedQuestionnaires = surveyDao.getAllQuestionnairesRaw()
                .filter { NotificationStateStore.isQuestionnairePublished(it) }

            val hadBaselineBeforePull = NotificationStateStore.isBaselineSeeded(applicationContext)
            if (!hadBaselineBeforePull && (preAnnonces.any { !it.idAnnonce.startsWith("ann-default") } || prePublishedQuestionnaires.isNotEmpty())) {
                NotificationStateStore.seedBaseline(
                    context = applicationContext,
                    annonceIds = preAnnonces.map { it.idAnnonce },
                    questionnaireIds = prePublishedQuestionnaires.map { it.idQuestionnaire }
                )
            }

            // 2. Push pending local surveys safely in background (non-blocking for pull)
            try {
                syncService.synchronizeAll(enqueteurId)
            } catch (_: Exception) {}

            // 3. Pull fresh questionnaires, questions, options, and announcements from Supabase
            val pullResult = syncService.pullFormsAndSchemaFromSupabase(enqueteurId, userRole)
            if (!pullResult.success) {
                return@withContext Result.retry()
            }

            val postAnnonces = surveyDao.getAllAnnoncesList()
            val postDestinataires = surveyDao.getAllAnnonceDestinatairesList()
            val allQuestionnairesRaw = surveyDao.getAllQuestionnairesRaw()
            val postPublishedQuestionnaires = allQuestionnairesRaw.filter {
                NotificationStateStore.isQuestionnairePublished(it)
            }

            // Unmark any questionnaires moved back to BROUILLON so re-publishing notifies again
            allQuestionnairesRaw
                .filter { !NotificationStateStore.isQuestionnairePublished(it) }
                .forEach { NotificationStateStore.unmarkQuestionnaire(applicationContext, it.idQuestionnaire) }

            // If this is the very first pull on a completely empty DB, record baseline without flooding
            if (!NotificationStateStore.isBaselineSeeded(applicationContext)) {
                NotificationStateStore.seedBaseline(
                    context = applicationContext,
                    annonceIds = postAnnonces.map { it.idAnnonce },
                    questionnaireIds = postPublishedQuestionnaires.map { it.idQuestionnaire }
                )
                return@withContext Result.success()
            }

            val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

            // 4. Notify for newly arrived announcements
            val newAnnonces = postAnnonces.filter { annonce ->
                !NotificationStateStore.hasNotifiedAnnonce(applicationContext, annonce.idAnnonce) &&
                    NotificationStateStore.isAnnonceEligibleForNotification(
                        annonce = annonce,
                        currentUser = sessionUser,
                        destinataires = postDestinataires
                    )
            }

            val notifiedAnnonceTitles = mutableListOf<String>()
            for (annonce in newAnnonces) {
                NotificationStateStore.markAnnonceNotified(applicationContext, annonce.idAnnonce)
                val title = annonce.titre.ifBlank { "Nouvelle annonce" }
                val body = annonce.contenu?.takeIf { it.isNotBlank() }
                    ?: "Une nouvelle directive officielle a été publiée."
                AndroidNotificationHelper.showAnnouncementNotification(
                    context = applicationContext,
                    title = title,
                    message = body,
                    notificationId = 10000 + (annonce.idAnnonce.hashCode() and 0x7FFFFFFF) % 9000,
                    annonceId = annonce.idAnnonce,
                    priority = annonce.priorite,
                    authorName = annonce.authorName
                )
                notifiedAnnonceTitles.add(title)

                if (sessionUser != null) {
                    try {
                        surveyDao.insertNotification(
                            NotificationEntity(
                                idUser = sessionUser.idUser,
                                type = "NOUVELLE_ANNONCE",
                                titre = title,
                                message = body,
                                lu = false,
                                createdAt = nowStr
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
            if (notifiedAnnonceTitles.size > 1) {
                AndroidNotificationHelper.showAnnouncementSummaryNotification(
                    applicationContext,
                    notifiedAnnonceTitles
                )
            }

            // 5. Notify for newly published questionnaires
            val newQuestionnaires = postPublishedQuestionnaires.filter { q ->
                !NotificationStateStore.hasNotifiedQuestionnaire(applicationContext, q.idQuestionnaire)
            }

            val notifiedQuestTitles = mutableListOf<String>()
            for (q in newQuestionnaires) {
                NotificationStateStore.markQuestionnaireNotified(applicationContext, q.idQuestionnaire)
                val qCount = try {
                    surveyDao.countQuestionsByQuestionnaire(q.idQuestionnaire)
                } catch (_: Exception) {
                    0
                }
                AndroidNotificationHelper.showQuestionnaireNotification(
                    context = applicationContext,
                    title = q.titre,
                    description = q.description,
                    questionnaireId = q.idQuestionnaire,
                    questionsCount = qCount
                )
                notifiedQuestTitles.add(q.titre)

                if (sessionUser != null) {
                    try {
                        surveyDao.insertNotification(
                            NotificationEntity(
                                idUser = sessionUser.idUser,
                                type = "NOUVEAU_QUESTIONNAIRE",
                                titre = "Nouveau questionnaire : ${q.titre}",
                                message = q.description ?: "Un nouveau questionnaire est disponible.",
                                idQuestionnaire = q.idQuestionnaire,
                                lu = false,
                                createdAt = nowStr
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
            if (notifiedQuestTitles.size > 1) {
                AndroidNotificationHelper.showQuestionnaireSummaryNotification(
                    applicationContext,
                    notifiedQuestTitles
                )
            }

            Result.success()
        } catch (e: Exception) {
            e.printStackTrace()
            Result.retry()
        }
    }
}
