package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object AndroidNotificationHelper {
    const val CHANNEL_ANNONCES_ID = "annonces_channel_id"
    private const val CHANNEL_ANNONCES_NAME = "Annonces & Directives"
    private const val CHANNEL_ANNONCES_DESC = "Notifications en direct des nouvelles annonces et directives terrain"

    const val CHANNEL_QUESTIONNAIRES_ID = "questionnaires_channel_id"
    private const val CHANNEL_QUESTIONNAIRES_NAME = "Nouveaux Questionnaires"
    private const val CHANNEL_QUESTIONNAIRES_DESC = "Alertes lorsqu'un nouveau questionnaire d'enquête est publié"

    private const val GROUP_ANNONCES = "com.example.wecollect.GROUP_ANNONCES"
    private const val GROUP_QUESTIONNAIRES = "com.example.wecollect.GROUP_QUESTIONNAIRES"

    private const val SUMMARY_ID_ANNONCES = 9001
    private const val SUMMARY_ID_QUESTIONNAIRES = 9002

    const val EXTRA_NAVIGATE_TAB = "extra_navigate_tab"
    const val EXTRA_ANNONCE_ID = "extra_annonce_id"
    const val EXTRA_QUESTIONNAIRE_ID = "extra_questionnaire_id"

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val annoncesChannel = NotificationChannel(
                CHANNEL_ANNONCES_ID,
                CHANNEL_ANNONCES_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_ANNONCES_DESC
                enableLights(true)
                lightColor = Color.parseColor("#0284C7")
                enableVibration(true)
                setShowBadge(true)
            }

            val questionnairesChannel = NotificationChannel(
                CHANNEL_QUESTIONNAIRES_ID,
                CHANNEL_QUESTIONNAIRES_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_QUESTIONNAIRES_DESC
                enableLights(true)
                lightColor = Color.parseColor("#0EA5E9")
                enableVibration(true)
                setShowBadge(true)
            }

            manager.createNotificationChannel(annoncesChannel)
            manager.createNotificationChannel(questionnairesChannel)
        }
    }

    fun showAnnouncementNotification(
        context: Context,
        title: String,
        message: String,
        notificationId: Int = 1001,
        annonceId: String? = null,
        priority: String = "NORMALE",
        authorName: String? = null
    ) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val isUrgent = priority.equals("URGENTE", ignoreCase = true) ||
            priority.equals("HAUTE", ignoreCase = true) ||
            priority.equals("IMPORTANTE", ignoreCase = true)

        val accentColor = if (isUrgent) Color.parseColor("#DC2626") else Color.parseColor("#0284C7")
        val subLabel = if (isUrgent) "Annonce urgente" else "Nouvelle annonce"
        val cleanTitle = title.ifBlank { "Nouvelle annonce terrain" }
        val cleanBody = message.ifBlank { "Une nouvelle directive officielle a été publiée." }

        val pendingIntent = buildTapIntent(
            context = context,
            requestCode = notificationId,
            targetTab = 0,
            annonceId = annonceId,
            questionnaireId = -1L
        )

        val style = NotificationCompat.BigTextStyle()
            .bigText(cleanBody)
            .setBigContentTitle(cleanTitle)
        if (!authorName.isNullOrBlank()) {
            style.setSummaryText("Par $authorName")
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ANNONCES_ID)
            .setSmallIcon(R.drawable.ic_notification_survey)
            .setColor(accentColor)
            .setSubText(subLabel)
            .setContentTitle(cleanTitle)
            .setContentText(cleanBody)
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(GROUP_ANNONCES)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(0, "Consulter", pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun showAnnouncementSummaryNotification(context: Context, titles: List<String>) {
        if (titles.size <= 1) return
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val pendingIntent = buildTapIntent(
            context = context,
            requestCode = SUMMARY_ID_ANNONCES,
            targetTab = 0,
            annonceId = null,
            questionnaireId = -1L
        )

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("${titles.size} nouvelles annonces reçues")
            .setSummaryText("Ouvrir pour consulter")
        titles.take(5).forEach { inboxStyle.addLine("• $it") }

        val summary = NotificationCompat.Builder(context, CHANNEL_ANNONCES_ID)
            .setSmallIcon(R.drawable.ic_notification_survey)
            .setColor(Color.parseColor("#0284C7"))
            .setContentTitle("${titles.size} nouvelles annonces")
            .setContentText(titles.firstOrNull() ?: "Consultez les nouvelles annonces")
            .setStyle(inboxStyle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP_ANNONCES)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(SUMMARY_ID_ANNONCES, summary)
        } catch (_: SecurityException) {
        }
    }

    fun showQuestionnaireNotification(
        context: Context,
        title: String,
        description: String?,
        questionnaireId: Long,
        questionsCount: Int = 0
    ) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val cleanTitle = title.ifBlank { "Questionnaire #$questionnaireId" }
        val notifTitle = "Nouveau questionnaire : $cleanTitle"
        val detailsPart = description?.trim()?.takeIf { it.isNotBlank() }
        val countPart = if (questionsCount > 0) "$questionsCount question(s) prête(s) pour la collecte." else "Prêt pour la collecte sur le terrain."
        val cleanBody = if (detailsPart != null) "$detailsPart\n$countPart" else countPart

        val notificationId = 20000 + (questionnaireId % Int.MAX_VALUE).toInt()
        val pendingIntent = buildTapIntent(
            context = context,
            requestCode = notificationId,
            targetTab = 2,
            annonceId = null,
            questionnaireId = questionnaireId
        )

        val style = NotificationCompat.BigTextStyle()
            .bigText(cleanBody)
            .setBigContentTitle(notifTitle)
            .setSummaryText("Disponible hors ligne après synchronisation")

        val builder = NotificationCompat.Builder(context, CHANNEL_QUESTIONNAIRES_ID)
            .setSmallIcon(R.drawable.ic_notification_survey)
            .setColor(Color.parseColor("#0EA5E9"))
            .setSubText("Nouveau formulaire")
            .setContentTitle(notifTitle)
            .setContentText(cleanBody)
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(GROUP_QUESTIONNAIRES)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(0, "Ouvrir le formulaire", pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun showQuestionnaireSummaryNotification(context: Context, titles: List<String>) {
        if (titles.size <= 1) return
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val pendingIntent = buildTapIntent(
            context = context,
            requestCode = SUMMARY_ID_QUESTIONNAIRES,
            targetTab = 2,
            annonceId = null,
            questionnaireId = -1L
        )

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("${titles.size} nouveaux questionnaires publiés")
            .setSummaryText("Prêts pour la collecte")
        titles.take(5).forEach { inboxStyle.addLine("• $it") }

        val summary = NotificationCompat.Builder(context, CHANNEL_QUESTIONNAIRES_ID)
            .setSmallIcon(R.drawable.ic_notification_survey)
            .setColor(Color.parseColor("#0EA5E9"))
            .setContentTitle("${titles.size} nouveaux questionnaires")
            .setContentText(titles.firstOrNull() ?: "Ouvrir pour commencer la collecte")
            .setStyle(inboxStyle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP_QUESTIONNAIRES)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(SUMMARY_ID_QUESTIONNAIRES, summary)
        } catch (_: SecurityException) {
        }
    }

    private fun buildTapIntent(
        context: Context,
        requestCode: Int,
        targetTab: Int,
        annonceId: String?,
        questionnaireId: Long
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_NAVIGATE_TAB, targetTab)
            if (!annonceId.isNullOrBlank()) {
                putExtra(EXTRA_ANNONCE_ID, annonceId)
            }
            if (questionnaireId > 0L) {
                putExtra(EXTRA_QUESTIONNAIRE_ID, questionnaireId)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
