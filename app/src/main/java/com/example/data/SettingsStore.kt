package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.jobSiteDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jobsite_quote_settings"
)

data class CachedCustomGeminiConfig(
    val apiKey: String,
    val testStatus: String,
    val testMessage: String,
    val testedAtMs: Long?
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val HOURLY_LABOR_RATE = doublePreferencesKey("hourly_labor_rate")
        val EMERGENCY_RATE_MULTIPLIER = doublePreferencesKey("emergency_rate_multiplier")
        val MATERIAL_MARKUP_PCT = doublePreferencesKey("material_markup_pct")
        val LABOR_MARKUP_PCT = doublePreferencesKey("labor_markup_pct")
        val TAX_RATE_PCT = doublePreferencesKey("tax_rate_pct")
        val TAX_MATERIALS_ONLY = booleanPreferencesKey("tax_materials_only")
        val CONTRACTOR_COMPANY = stringPreferencesKey("contractor_company")
        val CONTRACTOR_LICENSE = stringPreferencesKey("contractor_license")
        val CONTRACTOR_PHONE = stringPreferencesKey("contractor_phone")
        val CONTRACTOR_EMAIL = stringPreferencesKey("contractor_email")
        val CONTRACTOR_ADDRESS = stringPreferencesKey("contractor_address")
        val CONTRACTOR_CITY = stringPreferencesKey("contractor_city")
        val CONTRACTOR_STATE = stringPreferencesKey("contractor_state")
        val CONTRACTOR_ZIP = stringPreferencesKey("contractor_zip")
        val CONTRACTOR_WEBSITE = stringPreferencesKey("contractor_website")
        val CONTRACTOR_LOGO_PATH = stringPreferencesKey("contractor_logo_path")
        val CONTRACTOR_LOGO_DATA_URL = stringPreferencesKey("contractor_logo_data_url")
        val ACTIVE_ESTIMATE_ID = longPreferencesKey("active_estimate_id")
        val LAST_SIGNED_IN_UID = stringPreferencesKey("last_signed_in_uid")
        val LAST_ACTIVE_COMPANY_ID = stringPreferencesKey("last_active_company_id")
        val CUSTOM_GEMINI_API_KEY = stringPreferencesKey("admin_custom_gemini_api_key")
        val CUSTOM_GEMINI_KEY_UID = stringPreferencesKey("admin_custom_gemini_key_uid")
        val CUSTOM_GEMINI_KEY_COMPANY_ID = stringPreferencesKey("admin_custom_gemini_key_company_id")
        val CUSTOM_GEMINI_TEST_STATUS = stringPreferencesKey("admin_custom_gemini_test_status")
        val CREW_COST_PER_HOUR = doublePreferencesKey("crew_cost_per_hour")
        val TARGET_MARGIN_PCT = doublePreferencesKey("target_margin_pct")
        val HOURS_CUSHION_PCT = doublePreferencesKey("hours_cushion_pct")
        val PLUMBING_LABOR_RATE = doublePreferencesKey("plumbing_labor_rate")
        val KEPT_OLD_RATE = booleanPreferencesKey("kept_old_labor_rate")
        val JOB_START_HOUR = intPreferencesKey("calendar_job_start_hour")
        val JOB_REMINDER_LEAD_MIN = intPreferencesKey("calendar_job_reminder_lead_min")
        val CREW_COST_UPDATED_AT = longPreferencesKey("crew_cost_updated_at")
        val CUSTOM_GEMINI_TEST_MESSAGE = stringPreferencesKey("admin_custom_gemini_test_message")
        val CUSTOM_GEMINI_TESTED_AT_MS = longPreferencesKey("admin_custom_gemini_tested_at_ms")
    }

    val settingsFlow: Flow<GlobalSettings> = context.jobSiteDataStore.data.map { prefs ->
        val defaults = GlobalSettings()
        val storedLicenses = prefs[Keys.CONTRACTOR_LICENSE]
        val parsedLicenses = if (storedLicenses == null) {
            defaults.contractorLicenses
        } else {
            GlobalSettings.parseLicenseInput(storedLicenses)
        }
        GlobalSettings(
            hourlyLaborRate = prefs[Keys.HOURLY_LABOR_RATE] ?: defaults.hourlyLaborRate,
            emergencyRateMultiplier = prefs[Keys.EMERGENCY_RATE_MULTIPLIER] ?: defaults.emergencyRateMultiplier,
            materialMarkupPct = prefs[Keys.MATERIAL_MARKUP_PCT] ?: defaults.materialMarkupPct,
            laborMarkupPct = prefs[Keys.LABOR_MARKUP_PCT] ?: defaults.laborMarkupPct,
            taxRatePct = prefs[Keys.TAX_RATE_PCT] ?: defaults.taxRatePct,
            taxMaterialsOnly = prefs[Keys.TAX_MATERIALS_ONLY] ?: defaults.taxMaterialsOnly,
            contractorCompany = prefs[Keys.CONTRACTOR_COMPANY] ?: defaults.contractorCompany,
            contractorLicenses = parsedLicenses,
            contractorPhone = prefs[Keys.CONTRACTOR_PHONE] ?: defaults.contractorPhone,
            contractorEmail = prefs[Keys.CONTRACTOR_EMAIL] ?: defaults.contractorEmail,
            contractorAddress = prefs[Keys.CONTRACTOR_ADDRESS] ?: defaults.contractorAddress,
            contractorCity = prefs[Keys.CONTRACTOR_CITY] ?: defaults.contractorCity,
            contractorState = prefs[Keys.CONTRACTOR_STATE] ?: defaults.contractorState,
            contractorZip = prefs[Keys.CONTRACTOR_ZIP] ?: defaults.contractorZip,
            contractorWebsite = prefs[Keys.CONTRACTOR_WEBSITE] ?: defaults.contractorWebsite,
            contractorLogoPath = prefs[Keys.CONTRACTOR_LOGO_PATH] ?: defaults.contractorLogoPath,
            contractorLogoDataUrl = prefs[Keys.CONTRACTOR_LOGO_DATA_URL] ?: defaults.contractorLogoDataUrl,
            plumbingLaborRate = prefs[Keys.PLUMBING_LABOR_RATE] ?: com.example.domain.PlumbingRate.STARTING
        )
    }

    /** What one crew hour costs the company (wages + burden). Used for T&M job profit on the P&L. */
    val crewCostPerHourFlow: Flow<Double> = context.jobSiteDataStore.data.map { prefs ->
        prefs[Keys.CREW_COST_PER_HOUR] ?: 0.0
    }

    /** The margin the contractor wants on a job, to cover overhead and profit. Phillip's is about 15%. */
    val targetMarginPctFlow: Flow<Double> = context.jobSiteDataStore.data.map { prefs ->
        prefs[Keys.TARGET_MARGIN_PCT] ?: 15.0
    }

    suspend fun setTargetMarginPct(pct: Double) {
        context.jobSiteDataStore.edit { prefs -> prefs[Keys.TARGET_MARGIN_PCT] = pct }
    }

    /** The hours cushion new quotes start with, in percent. */
    val hoursCushionPctFlow: Flow<Double> = context.jobSiteDataStore.data.map { prefs ->
        prefs[Keys.HOURS_CUSHION_PCT] ?: HoursCushion.STARTING_PCT
    }

    suspend fun setHoursCushionPct(pct: Double) {
        context.jobSiteDataStore.edit { it[Keys.HOURS_CUSHION_PCT] = pct.coerceIn(0.0, HoursCushion.MAX_PCT) }
    }

    /** Said no to [com.example.domain.RateSwitch], so it doesn't ask on this phone again. */
    val keptOldRateFlow: Flow<Boolean> = context.jobSiteDataStore.data.map { it[Keys.KEPT_OLD_RATE] ?: false }

    suspend fun keepOldRate() {
        context.jobSiteDataStore.edit { it[Keys.KEPT_OLD_RATE] = true }
    }

    /** Calendar: what time jobs start on their scheduled day, and how long before to remind (-1 = off). */
    val jobReminderPrefsFlow: Flow<Pair<Int, Int>> = context.jobSiteDataStore.data.map { prefs ->
        (prefs[Keys.JOB_START_HOUR] ?: 7) to (prefs[Keys.JOB_REMINDER_LEAD_MIN] ?: 1440)
    }

    suspend fun setJobReminderPrefs(startHour: Int, leadMinutes: Int) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.JOB_START_HOUR] = startHour.coerceIn(0, 23)
            prefs[Keys.JOB_REMINDER_LEAD_MIN] = leadMinutes.coerceIn(-1, 10080)
        }
    }

    suspend fun getCrewCost(): Pair<Double, Long> {
        val prefs = context.jobSiteDataStore.data.first()
        return (prefs[Keys.CREW_COST_PER_HOUR] ?: 0.0) to (prefs[Keys.CREW_COST_UPDATED_AT] ?: 0L)
    }

    suspend fun setCrewCost(costPerHour: Double, updatedAt: Long) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.CREW_COST_PER_HOUR] = costPerHour.coerceAtLeast(0.0)
            prefs[Keys.CREW_COST_UPDATED_AT] = updatedAt
        }
    }

    val activeEstimateIdFlow: Flow<Long?> = context.jobSiteDataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_ESTIMATE_ID]
    }

    suspend fun updateSettings(settings: GlobalSettings) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.HOURLY_LABOR_RATE] = settings.hourlyLaborRate.coerceAtLeast(0.0)
            // The company's copy in the cloud doesn't have it, so a blank never wipes this phone's
            settings.plumbingLaborRate?.let { prefs[Keys.PLUMBING_LABOR_RATE] = it.coerceAtLeast(0.0) }
            prefs[Keys.EMERGENCY_RATE_MULTIPLIER] = settings.safeEmergencyMultiplier
            prefs[Keys.MATERIAL_MARKUP_PCT] = settings.materialMarkupPct.coerceAtLeast(0.0)
            prefs[Keys.LABOR_MARKUP_PCT] = settings.laborMarkupPct.coerceAtLeast(0.0)
            prefs[Keys.TAX_RATE_PCT] = settings.taxRatePct.coerceAtLeast(0.0)
            prefs[Keys.TAX_MATERIALS_ONLY] = settings.taxMaterialsOnly
            prefs[Keys.CONTRACTOR_COMPANY] = settings.contractorCompany
            prefs[Keys.CONTRACTOR_LICENSE] = settings.cleanLicenses.joinToString("\n")
            prefs[Keys.CONTRACTOR_PHONE] = settings.contractorPhone
            prefs[Keys.CONTRACTOR_EMAIL] = settings.contractorEmail
            prefs[Keys.CONTRACTOR_ADDRESS] = settings.contractorAddress
            prefs[Keys.CONTRACTOR_CITY] = settings.contractorCity
            prefs[Keys.CONTRACTOR_STATE] = settings.contractorState
            prefs[Keys.CONTRACTOR_ZIP] = settings.contractorZip
            prefs[Keys.CONTRACTOR_WEBSITE] = settings.contractorWebsite
            prefs[Keys.CONTRACTOR_LOGO_PATH] = settings.contractorLogoPath
            prefs[Keys.CONTRACTOR_LOGO_DATA_URL] = settings.contractorLogoDataUrl
        }
    }

    suspend fun setActiveEstimateId(estimateId: Long) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_ESTIMATE_ID] = estimateId
        }
    }

    suspend fun clearActiveEstimateId() {
        context.jobSiteDataStore.edit { prefs ->
            prefs.remove(Keys.ACTIVE_ESTIMATE_ID)
        }
    }

    suspend fun getLastSignedInUid(): String? =
        context.jobSiteDataStore.data.first()[Keys.LAST_SIGNED_IN_UID]

    suspend fun setLastSignedInUid(uid: String) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.LAST_SIGNED_IN_UID] = uid
        }
    }

    suspend fun getLastActiveCompanyId(): String? =
        context.jobSiteDataStore.data.first()[Keys.LAST_ACTIVE_COMPANY_ID]

    suspend fun setLastActiveCompanyId(companyId: String) {
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.LAST_ACTIVE_COMPANY_ID] = companyId
        }
    }

    suspend fun getCachedAdminGeminiConfig(uid: String, companyId: String): CachedCustomGeminiConfig? {
        if (uid.isBlank() || companyId.isBlank()) return null
        val prefs = context.jobSiteDataStore.data.first()
        val cachedUid = prefs[Keys.CUSTOM_GEMINI_KEY_UID].orEmpty()
        val cachedCompanyId = prefs[Keys.CUSTOM_GEMINI_KEY_COMPANY_ID].orEmpty()
        val cachedKey = prefs[Keys.CUSTOM_GEMINI_API_KEY].orEmpty().trim()
        if (cachedUid != uid || cachedCompanyId != companyId || cachedKey.isBlank()) {
            return null
        }
        return CachedCustomGeminiConfig(
            apiKey = cachedKey,
            testStatus = prefs[Keys.CUSTOM_GEMINI_TEST_STATUS] ?: CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
            testMessage = prefs[Keys.CUSTOM_GEMINI_TEST_MESSAGE].orEmpty(),
            testedAtMs = prefs[Keys.CUSTOM_GEMINI_TESTED_AT_MS]
        )
    }

    suspend fun saveCachedAdminGeminiConfig(
        uid: String,
        companyId: String,
        apiKey: String,
        testStatus: String,
        testMessage: String,
        testedAtMs: Long?
    ) {
        if (uid.isBlank() || companyId.isBlank() || apiKey.isBlank()) return
        context.jobSiteDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_GEMINI_KEY_UID] = uid
            prefs[Keys.CUSTOM_GEMINI_KEY_COMPANY_ID] = companyId
            prefs[Keys.CUSTOM_GEMINI_API_KEY] = apiKey.trim()
            prefs[Keys.CUSTOM_GEMINI_TEST_STATUS] = CloudCompanyPrivateAiConfig.normalizeTestStatus(testStatus)
            prefs[Keys.CUSTOM_GEMINI_TEST_MESSAGE] = testMessage.trim()
            if (testedAtMs != null && testedAtMs >= 0L) {
                prefs[Keys.CUSTOM_GEMINI_TESTED_AT_MS] = testedAtMs
            } else {
                prefs.remove(Keys.CUSTOM_GEMINI_TESTED_AT_MS)
            }
        }
    }

    suspend fun clearCachedAdminGeminiConfig() {
        context.jobSiteDataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_GEMINI_API_KEY)
            prefs.remove(Keys.CUSTOM_GEMINI_KEY_UID)
            prefs.remove(Keys.CUSTOM_GEMINI_KEY_COMPANY_ID)
            prefs.remove(Keys.CUSTOM_GEMINI_TEST_STATUS)
            prefs.remove(Keys.CUSTOM_GEMINI_TEST_MESSAGE)
            prefs.remove(Keys.CUSTOM_GEMINI_TESTED_AT_MS)
        }
    }

    /** Every saved setting for a backup. The Gemini key is left out, because a backup drive can get lost. */
    suspend fun backupValues(): Map<String, String> = context.jobSiteDataStore.data.first().asMap()
        .filterKeys { !it.name.startsWith("admin_custom_gemini") && it != Keys.CONTRACTOR_LOGO_DATA_URL }
        .map { (k, v) -> k.name to v.toString() }.toMap()

    suspend fun getCurrentSettingsSnapshot(): GlobalSettings = settingsFlow.first()
}
