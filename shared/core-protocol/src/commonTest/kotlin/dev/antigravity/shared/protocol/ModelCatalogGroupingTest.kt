package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ThinkingEffortLevel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelCatalogGroupingTest {

    @Test
    fun parseClientModelConfigsGroupsFlatDesktopEffortVariantsAndPreservesValidIds() {
        val payload = Json.parseToJsonElement(
            """
            {
              "clientModelConfigs": [
                {
                  "label": "Gemini 4 Neon (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M41" },
                  "tagTitle": "New",
                  "isRecommended": true
                },
                {
                  "label": "Gemini 4 Neon (XHigh)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M42" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Neon (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M40" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Neon (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M39" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Carbon (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M44" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Carbon (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M45" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Carbon (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M43" },
                  "tagTitle": "New"
                },
                {
                  "label": "Gemini 4 Argon (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M47" },
                  "tagTitle": "Leaving Soon"
                },
                {
                  "label": "Gemini 4 Argon (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M46" },
                  "tagTitle": "Leaving Soon"
                },
                {
                  "label": "Gemini 4 Argon (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M48" },
                  "tagTitle": "Leaving Soon"
                },
                {
                  "label": "Orchestrator (Neon)",
                  "modelOrAlias": { "alias": "ORCHESTRATOR_NEON" },
                  "isOrchestrator": true,
                  "tagTitle": "New"
                },
                {
                  "label": "Orchestrator (Carbon)",
                  "modelOrAlias": { "alias": "ORCHESTRATOR_CARBON" },
                  "isOrchestrator": true,
                  "tagTitle": "New"
                },
                {
                  "label": "Orchestrator (Argon)",
                  "modelOrAlias": { "alias": "ORCHESTRATOR_ARGON" },
                  "isOrchestrator": true,
                  "tagTitle": "New"
                },
                {
                  "label": "Claude Opus 5.5 (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M51" },
                  "tagTitle": "New"
                },
                {
                  "label": "Claude Opus 5.5 (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M52" },
                  "tagTitle": "New"
                },
                {
                  "label": "Claude Opus 5.5 (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M53" },
                  "tagTitle": "New"
                },
                {
                  "label": "GPT-OSS 120B (Medium)",
                  "modelOrAlias": { "model": "MODEL_OPENAI_GPT_OSS_120B_MEDIUM" },
                  "tagTitle": "Notice"
                }
              ],
              "defaultOverrideModelConfig": {
                "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M42" }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val slice = V233RpcPayloadCodec.parseClientModelConfigsResponse(payload)
        assertNotNull(slice)

        // All 17 raw upstream IDs are preserved in validIds
        assertEquals(17, slice.validIds.size)
        assertTrue("MODEL_PLACEHOLDER_M39" in slice.validIds)
        assertTrue("MODEL_PLACEHOLDER_M42" in slice.validIds)
        assertTrue("ORCHESTRATOR_NEON" in slice.validIds)
        assertEquals("MODEL_PLACEHOLDER_M42", slice.defaultModelId)

        // Flat effort variants are collapsed into clean model families (zero duplicate Neon/Carbon rows)
        assertEquals(
            listOf(
                "Gemini 4 Neon",
                "Gemini 4 Carbon",
                "Gemini 4 Argon",
                "Orchestrator (Neon)",
                "Orchestrator (Carbon)",
                "Orchestrator (Argon)",
                "Claude Opus 5.5",
                "GPT-OSS 120B (Medium)",
            ),
            slice.models.map { it.displayName },
        )

        // Gemini 4 Neon has all 4 levels in canonical order and honors defaultOverrideModelConfig (XHigh)
        val neon = slice.models.first { it.displayName == "Gemini 4 Neon" }
        assertEquals(
            listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA,
            ),
            neon.supportedEfforts,
        )
        assertEquals(ThinkingEffortLevel.EXTRA, neon.thinkingEffort)
        assertEquals("MODEL_PLACEHOLDER_M42", neon.modelId)
        assertEquals("MODEL_PLACEHOLDER_M39", neon.resolvedModelId(ThinkingEffortLevel.LOW))
        assertEquals("MODEL_PLACEHOLDER_M40", neon.resolvedModelId(ThinkingEffortLevel.MEDIUM))
        assertEquals("MODEL_PLACEHOLDER_M41", neon.resolvedModelId(ThinkingEffortLevel.HIGH))
        assertEquals("MODEL_PLACEHOLDER_M42", neon.resolvedModelId(ThinkingEffortLevel.EXTRA))
        assertTrue(neon.containsModelId("MODEL_PLACEHOLDER_M39"))
        assertTrue(neon.isNewBadge)

        // Gemini 4 Carbon has ONLY 3 levels (Low, Medium, High) — NO Extra High
        val carbon = slice.models.first { it.displayName == "Gemini 4 Carbon" }
        assertEquals(
            listOf(ThinkingEffortLevel.LOW, ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH),
            carbon.supportedEfforts,
        )
        assertEquals(ThinkingEffortLevel.MEDIUM, carbon.thinkingEffort)
        assertEquals("MODEL_PLACEHOLDER_M44", carbon.modelId)
        assertEquals("MODEL_PLACEHOLDER_M45", carbon.resolvedModelId(ThinkingEffortLevel.HIGH))

        // Gemini 4 Argon carries "Leaving Soon" and is NOT marked New
        val argon = slice.models.first { it.displayName == "Gemini 4 Argon" }
        assertEquals("Leaving Soon", argon.badgeTag)
        assertFalse(argon.isNewBadge)

        // Orchestrator presets remain distinct with empty supportedEfforts
        val orchestrators = slice.models.filter { it.isOrchestrator }
        assertEquals(3, orchestrators.size)
        assertTrue(orchestrators.all { it.supportedEfforts.isEmpty() && !it.supportsEffortAdjustment })
        assertEquals("Carbon plans · Hydrogen executes", orchestrators[1].orchestratorSubtitle)

        // Single-variant GPT-OSS 120B (Medium) keeps its full title and hides effort selector
        val gptOss = slice.models.first { it.displayName == "GPT-OSS 120B (Medium)" }
        assertTrue(gptOss.supportedEfforts.isEmpty())
        assertFalse(gptOss.supportsEffortAdjustment)
        assertEquals("Notice", gptOss.badgeTag)

        // Partitioning primary vs extra works cleanly with live MODEL_PLACEHOLDER_Mxx IDs
        val (primary, extra) = CascadeModelConfig.partitionPrimaryAndExtraModels(slice.models)
        assertEquals(
            listOf("Gemini 4 Neon", "Gemini 4 Carbon", "Gemini 4 Argon", "Claude Opus 5.5", "GPT-OSS 120B (Medium)"),
            primary.map { it.displayName },
        )
        assertTrue(extra.isEmpty())
    }

    @Test
    fun testUsageQuotaParsesResetTimestampsAndSynthesizesFromPerModelQuotaInfo() {
        val nowMs = 1_764_800_000_000L // 2025-12-03T22:13:20Z
        // 1. Direct usageQuota with ISO-8601 reset timestamps & compact countdown formatting
        val quotaObj = Json.parseToJsonElement(
            """
            {
              "geminiWeeklyRemaining": 0.87,
              "geminiFiveHourRemaining": 0.64,
              "partnerWeeklyRemaining": 0.88,
              "partnerFiveHourRemaining": 0.75,
              "geminiWeeklyResetTime": "2025-12-10T14:13:20Z",
              "geminiFiveHourResetTime": "2025-12-04T00:17:20Z",
              "partnerWeeklyResetLabel": "6d 21h",
              "partnerFiveHourResetLabel": "Resets in 2h 47m",
              "planDisplayName": "Google AI Ultra"
            }
            """.trimIndent(),
        ).jsonObject

        val parsed = V233RpcPayloadCodec.parseUsageQuota(quotaObj, nowEpochMs = nowMs)
        assertEquals(87, parsed.geminiWeeklyPercent)
        assertEquals(64, parsed.geminiFiveHourPercent)
        assertEquals(88, parsed.partnerWeeklyPercent)
        assertEquals(75, parsed.partnerFiveHourPercent)
        assertEquals("6d 16h", parsed.geminiWeeklyResetLabel)
        assertEquals("2h 4m", parsed.geminiFiveHourResetLabel)
        assertEquals("Resets in 6d 16h", parsed.resolvedGeminiWeeklyResetText(dev.antigravity.shared.model.AppLanguage.ENGLISH))
        assertEquals("6天16小时后重置", parsed.resolvedGeminiWeeklyResetText(dev.antigravity.shared.model.AppLanguage.ZH_HANS))
        assertEquals("Resets in 2h 4m", parsed.resolvedGeminiFiveHourResetText(dev.antigravity.shared.model.AppLanguage.ENGLISH))
        assertEquals("Resets in 6d 21h", parsed.resolvedPartnerWeeklyResetText(dev.antigravity.shared.model.AppLanguage.ENGLISH))
        assertEquals("Resets in 2h 47m", parsed.resolvedPartnerFiveHourResetText(dev.antigravity.shared.model.AppLanguage.ENGLISH))

        // 2. Fallback synthesis from per-model quotaInfo when top-level usageQuota is absent
        val modelConfigsPayload = Json.parseToJsonElement(
            """
            {
              "clientModelConfigs": [
                {
                  "label": "Gemini 4 Neon",
                  "modelOrAlias": { "model": "MODEL_GOOGLE_GEMINI_4_NEON" },
                  "quotaInfo": { "remainingFraction": 0.64, "resetTime": "2025-12-04T00:17:20Z" },
                  "weeklyQuotaInfo": { "remainingFraction": 0.87, "resetTime": "2025-12-10T14:13:20Z" }
                },
                {
                  "label": "Claude Opus 5.5",
                  "modelOrAlias": { "model": "MODEL_CLAUDE_5_5_OPUS_THINKING" },
                  "quotaInfo": { "remainingFraction": 0.75, "resetLabel": "2h 47m" },
                  "weeklyQuotaInfo": { "remainingFraction": 0.88, "resetLabel": "6d 21h" }
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val synthesized = V233RpcPayloadCodec.synthesizeUsageQuotaFromClientModelConfigs(
            configs = modelConfigsPayload["clientModelConfigs"] as kotlinx.serialization.json.JsonArray,
            nowEpochMs = nowMs,
        )
        assertNotNull(synthesized)
        assertEquals(87, synthesized.geminiWeeklyPercent)
        assertEquals(64, synthesized.geminiFiveHourPercent)
        assertEquals(88, synthesized.partnerWeeklyPercent)
        assertEquals(75, synthesized.partnerFiveHourPercent)
        assertEquals("6d 16h", synthesized.geminiWeeklyResetLabel)
        assertEquals("2h 4m", synthesized.geminiFiveHourResetLabel)
        assertEquals("6d 21h", synthesized.partnerWeeklyResetLabel)
        assertEquals("2h 47m", synthesized.partnerFiveHourResetLabel)

        // 3. `parseClientModelConfigsResponse` preserves distinct weekly vs 5h percentages from `detailed`
        val parsedSlice = V233RpcPayloadCodec.parseClientModelConfigsResponse(modelConfigsPayload)
        assertNotNull(parsedSlice?.quota)
        assertEquals(87, parsedSlice?.quota?.geminiWeeklyPercent)
        assertEquals(64, parsedSlice?.quota?.geminiFiveHourPercent)
        assertEquals(88, parsedSlice?.quota?.partnerWeeklyPercent)
        assertEquals(75, parsedSlice?.quota?.partnerFiveHourPercent)
    }

    @Test
    fun testParseRetrieveUserQuotaSummaryResponseExtractsDistinctWeeklyAndFiveHourPools() {
        val nowMs = 1_764_800_000_000L // 2025-12-03T22:13:20Z
        val payload = Json.parseToJsonElement(
            """
            {
              "response": {
                "groups": [
                  {
                    "displayName": "Gemini Models",
                    "buckets": [
                      {
                        "bucketId": "gemini-weekly",
                        "displayName": "Weekly limit",
                        "window": "weekly",
                        "remainingFraction": 0.36,
                        "resetTime": "2025-12-09T19:13:20Z"
                      },
                      {
                        "bucketId": "gemini-5h",
                        "displayName": "5h limit",
                        "window": "5h",
                        "remainingFraction": 0.82,
                        "resetTime": "2025-12-03T22:53:20Z"
                      }
                    ]
                  },
                  {
                    "displayName": "Claude and GPT models",
                    "buckets": [
                      {
                        "bucketId": "partner-weekly",
                        "displayName": "Weekly limit",
                        "window": "weekly",
                        "remainingFraction": 0.02,
                        "resetTime": "2025-12-07T09:13:20Z"
                      },
                      {
                        "bucketId": "partner-5h",
                        "displayName": "5h limit",
                        "window": "5h",
                        "remainingFraction": 1.0,
                        "resetTime": "2025-12-04T03:12:20Z"
                      }
                    ]
                  }
                ]
              }
            }
            """.trimIndent(),
        ).jsonObject

        val quota = V233RpcPayloadCodec.parseRetrieveUserQuotaSummaryResponse(
            resp = payload,
            fallbackPlanName = "Google AI Ultra",
            nowEpochMs = nowMs,
        )
        assertNotNull(quota)
        assertEquals("Google AI Ultra", quota.planTierLabel)
        assertEquals(36, quota.geminiWeeklyPercent)
        assertEquals(82, quota.geminiFiveHourPercent)
        assertEquals(2, quota.partnerWeeklyPercent)
        assertEquals(100, quota.partnerFiveHourPercent)
        assertEquals("5d 21h", quota.geminiWeeklyResetLabel)
        assertEquals("40m", quota.geminiFiveHourResetLabel)
        assertEquals("3d 11h", quota.partnerWeeklyResetLabel)
        assertEquals("4h 59m", quota.partnerFiveHourResetLabel)
        assertEquals(true, quota.isQuotaWarning)
    }

    @Test
    fun parseStarterAccountUserStatusPreservesDisabledPaidProModelsAndSynthesizesQuota() {
        val userStatusPayload = Json.parseToJsonElement(
            """
            {
              "userStatus": {
                "name": "Demo User",
                "userTier": {
                  "id": "g1-free-tier",
                  "name": "Antigravity Starter",
                  "upgradeSubscriptionUri": "https://one.google.com/about/google-ai-plans/"
                },
                "planStatus": {
                  "planInfo": {
                    "teamsTier": "TEAMS_TIER_FREE",
                    "planName": "Antigravity Starter"
                  }
                },
                "cascadeModelConfigData": {
                  "clientModelSorts": [
                    {
                      "name": "recommended",
                      "groups": [
                        {
                          "modelLabels": [
                            "Gemini 4 Hydrogen High",
                            "Gemini 4 Hydrogen Medium",
                            "Gemini 4 Carbon",
                            "Gemini 4 Neon",
                            "Claude Opus 5.5",
                            "Claude Sonnet 5.5"
                          ]
                        }
                      ]
                    }
                  ],
                  "clientModelConfigs": [
                    {
                      "label": "Gemini 4 Carbon",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M44" },
                      "disabled": true,
                      "tagTitle": "Paid Pro"
                    },
                    {
                      "label": "Gemini 4 Neon",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M41" },
                      "allowedTiers": ["TEAMS_TIER_PRO", "TEAMS_TIER_ULTRA"]
                    },
                    {
                      "label": "Claude Opus 5.5",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M52" },
                      "requiresUpgrade": true,
                      "tagTitle": "Paid Pro"
                    },
                    {
                      "label": "Claude Sonnet 5.5",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M55" },
                      "modelStatus": "MODEL_STATUS_DISABLED",
                      "requiresPaidPlan": true
                    },
                    {
                      "label": "Gemini 4 Hydrogen High",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M49" },
                      "tagTitle": "New",
                      "isRecommended": true,
                      "quotaInfo": {
                        "remainingFraction": 0.85,
                        "resetTime": "2026-12-05T00:00:00Z"
                      }
                    },
                    {
                      "label": "Gemini 4 Hydrogen Medium",
                      "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M48" },
                      "tagTitle": "New",
                      "quotaInfo": {
                        "remainingFraction": 0.85
                      }
                    },
                    {
                      "label": "Internal Debug Model",
                      "modelOrAlias": { "model": "MODEL_INTERNAL_ONLY" },
                      "isInternal": true
                    }
                  ],
                  "defaultOverrideModelConfig": {
                    "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M41" }
                  }
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val tierInfo = V233RpcPayloadCodec.parseUserAccountTierInfo(userStatusPayload)
        assertNotNull(tierInfo)
        assertEquals("Antigravity Starter", tierInfo.planDisplayName)
        assertTrue(tierInfo.isStarterOrFreeTier)
        assertFalse(tierInfo.isTierAllowed(listOf("TEAMS_TIER_PRO", "TEAMS_TIER_ULTRA")))

        val slice = V233RpcPayloadCodec.parseClientModelConfigsResponse(
            obj = userStatusPayload,
            accountTier = tierInfo,
        )
        assertNotNull(slice)

        // Internal model is excluded; enabled Hydrogen + 4 Paid Pro disabled models are ordered by clientModelSorts
        assertEquals(
            listOf(
                "Gemini 4 Hydrogen",
                "Gemini 4 Carbon",
                "Gemini 4 Neon",
                "Claude Opus 5.5",
                "Claude Sonnet 5.5",
            ),
            slice.models.map { it.displayName },
        )

        // Enabled Hydrogen groups space-delimited variants and preserves New badge
        val hydrogen = slice.models.first { it.displayName == "Gemini 4 Hydrogen" }
        assertFalse(hydrogen.isDisabled)
        assertTrue(hydrogen.isSelectable)
        assertTrue(hydrogen.isNewBadge)
        assertEquals(
            listOf(ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH),
            hydrogen.supportedEfforts,
        )
        assertEquals("MODEL_PLACEHOLDER_M49", hydrogen.resolvedModelId(ThinkingEffortLevel.HIGH))
        assertEquals("MODEL_PLACEHOLDER_M48", hydrogen.resolvedModelId(ThinkingEffortLevel.MEDIUM))

        // Disabled Paid Pro models are preserved with locked badges, zero effort chips, and excluded from validIds/defaultModelId
        val disabled = CascadeModelConfig.disabledModels(slice.models)
        assertEquals(
            listOf("Gemini 4 Carbon", "Gemini 4 Neon", "Claude Opus 5.5", "Claude Sonnet 5.5"),
            disabled.map { it.displayName },
        )
        assertTrue(disabled.all { it.isDisabled && !it.isSelectable && it.requiresPaidPlan && it.supportedEfforts.isEmpty() && !it.isNewBadge })
        assertEquals("Unavailable", disabled[0].resolvedDisabledBadge(dev.antigravity.shared.model.AppLanguage.ENGLISH))
        assertEquals("不可用", disabled[0].resolvedDisabledBadge(dev.antigravity.shared.model.AppLanguage.ZH_HANS))

        assertEquals(setOf("MODEL_PLACEHOLDER_M49", "MODEL_PLACEHOLDER_M48"), slice.validIds)
        assertFalse("MODEL_PLACEHOLDER_M41" in slice.validIds)
        assertEquals("MODEL_PLACEHOLDER_M49", slice.defaultModelId)

        val (primary, extra) = CascadeModelConfig.partitionPrimaryAndExtraModels(slice.models)
        assertEquals(listOf("Gemini 4 Hydrogen"), primary.map { it.displayName })
        assertTrue(extra.isEmpty())

        // Synthesized quota reflects Starter plan name and per-model remaining fraction
        val quota = assertNotNull(slice.quota)
        assertEquals("Antigravity Starter", quota.planTierLabel)
        assertEquals(85, quota.geminiFiveHourPercent)
    }

    @Test
    fun fetchModelCatalogQueriesGetUserStatusAndMarksOfflineFallbackAsNonLive() = runTest {
        val lock = kotlinx.coroutines.sync.Mutex()
        val requestedMethods = mutableListOf<String>()
        var failsWith: HttpStatusCode? = null
        val mockEngine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast('/')
            lock.withLock { requestedMethods.add(method) }
            val failure = failsWith
            if (failure != null) {
                respond(content = "refused", status = failure)
            } else if (method == "GetUserStatus") {
                respond(
                    content = """
                    {
                      "userStatus": {
                        "userTier": {
                          "id": "starter",
                          "name": "Antigravity Starter"
                        },
                        "cascadeModelConfigData": {
                          "clientModelConfigs": [
                            {
                              "label": "Gemini 4 Hydrogen High",
                              "modelOrAlias": { "model": "MODEL_HYDROGEN_HIGH" },
                              "tagTitle": "New",
                              "isRecommended": true
                            },
                            {
                              "label": "Gemini 4 Carbon",
                              "modelOrAlias": { "model": "MODEL_CARBON_PRO" },
                              "disabled": true,
                              "tagTitle": "Paid Pro"
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "devstation-mac-mini",
                hostname = "Mac Mini",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42100",
                isOnline = true,
            ),
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(mockEngine),
        )

        val liveResult = client.fetchModelCatalog(forceRefresh = true)
        assertTrue(liveResult.isFromLiveServer)
        assertEquals("Antigravity Starter", liveResult.accountPlanDisplayName)
        assertTrue(liveResult.isStarterOrFreeTier)
        assertEquals(listOf("Gemini 4 Hydrogen High", "Gemini 4 Carbon"), liveResult.models.map { it.displayName })
        assertTrue(liveResult.models.first().supportedEfforts.isEmpty())
        assertTrue(liveResult.models.last().isDisabled)
        assertTrue("GetUserStatus" in requestedMethods)

        assertNull(liveResult.error)

        failsWith = HttpStatusCode.ServiceUnavailable
        val offlineResult = client.fetchModelCatalog(forceRefresh = true)
        assertFalse(offlineResult.isFromLiveServer)
        assertEquals(CascadeModelConfig.liveDefaultCatalog, offlineResult.models)
        assertEquals(503, (offlineResult.error as? AntigravityRpcError.HttpError)?.statusCode)

        // A rejected session must not look like a computer without models.
        failsWith = HttpStatusCode.Unauthorized
        val rejectedResult = client.fetchModelCatalog(forceRefresh = true)
        assertFalse(rejectedResult.isFromLiveServer)
        val rejection = rejectedResult.error
        assertTrue(
            rejection is AntigravityRpcError.Unauthorized ||
                (rejection as? AntigravityRpcError.HttpError)?.statusCode == 401,
        )
    }

    @Test
    fun partitionPrimaryAndExtraModelsStrictlyPreservesServerClientModelSortsOrder() {
        val payload = Json.parseToJsonElement(
            """
            {
              "clientModelSorts": [
                {
                  "name": "recommended",
                  "groups": [
                    {
                      "modelLabels": [
                        "Gemini Neon (High)",
                        "Gemini Neon (Low)",
                        "Gemini Carbon (High)",
                        "Gemini Carbon (Medium)",
                        "Gemini Helium (High)",
                        "Gemini Helium (Low)",
                        "Gemini Hydrogen (High)",
                        "Gemini Hydrogen (Medium)",
                        "Claude Opus 5.5 (High)",
                        "Claude Opus 5.5 (Medium)",
                        "Claude Sonnet 5.5 (High)",
                        "Claude Sonnet 5.5 (Medium)",
                        "GPT-OSS 120B (Medium)"
                      ]
                    }
                  ]
                }
              ],
              "clientModelConfigs": [
                {
                  "label": "Claude Opus 5.5 (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M61" }
                },
                {
                  "label": "Claude Opus 5.5 (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M60" }
                },
                {
                  "label": "Gemini Helium (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M55" }
                },
                {
                  "label": "Gemini Helium (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M54" }
                },
                {
                  "label": "Orchestrator (Neon)",
                  "modelOrAlias": { "alias": "ORCHESTRATOR_NEON" },
                  "isOrchestrator": true
                },
                {
                  "label": "GPT-OSS 120B (Medium)",
                  "modelOrAlias": { "model": "MODEL_OPENAI_GPT_OSS_120B_MEDIUM" }
                },
                {
                  "label": "Claude Sonnet 5.5 (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M63" }
                },
                {
                  "label": "Claude Sonnet 5.5 (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M62" }
                },
                {
                  "label": "Gemini Hydrogen (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M57" }
                },
                {
                  "label": "Gemini Hydrogen (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M56" }
                },
                {
                  "label": "Gemini Carbon (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M53" }
                },
                {
                  "label": "Gemini Carbon (Medium)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M52" }
                },
                {
                  "label": "Gemini Neon (High)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M51" },
                  "isRecommended": true
                },
                {
                  "label": "Gemini Neon (Low)",
                  "modelOrAlias": { "model": "MODEL_PLACEHOLDER_M50" }
                },
                {
                  "label": "Locked Ultra Model",
                  "modelOrAlias": { "model": "MODEL_LOCKED_ULTRA" },
                  "disabled": true
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val slice = assertNotNull(V233RpcPayloadCodec.parseClientModelConfigsResponse(payload))
        val (primary, extra) = CascadeModelConfig.partitionPrimaryAndExtraModels(slice.models)

        assertEquals(
            listOf(
                "Gemini Neon",
                "Gemini Carbon",
                "Gemini Helium",
                "Gemini Hydrogen",
                "Claude Opus 5.5",
                "Claude Sonnet 5.5",
            ),
            primary.map { it.displayName },
        )
        assertEquals(listOf("GPT-OSS 120B (Medium)"), extra.map { it.displayName })

        // Deduplicates duplicate modelIds while preserving exact input order
        val withDuplicate = listOf(slice.models.first { it.displayName == "Gemini Neon" }) + slice.models
        val (dedupedPrimary, dedupedExtra) = CascadeModelConfig.partitionPrimaryAndExtraModels(withDuplicate)
        assertEquals(primary.map { it.modelId }, dedupedPrimary.map { it.modelId })
        assertEquals(extra.map { it.modelId }, dedupedExtra.map { it.modelId })
    }

    @Test
    fun userInitiatedModelCatalogBypassesCloudRelayMetadataSheddingWhileBackgroundRespectsIt() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "inst-model-shed-1"
            val stateMutex = Mutex()
            var proxyCalls = 0
            var failListWith504 = false
            val validKey = "AI" + "zaSyMODELSHED0000000000000000000000000"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> if (stateMutex.withLock { failListWith504 }) {
                        respond(
                            content = "gateway timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    } else {
                        respond(
                            content = """[[["$hostUuid",["demo-mac","2.43.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        stateMutex.withLock { proxyCalls += 1 }
                        val bodyText = req.body.toByteArray().decodeToString()
                        val jspb = Json.parseToJsonElement(bodyText).jsonArray
                        val rpcPath = jspb[1].jsonPrimitive.content
                        val innerJson = if (rpcPath.endsWith("/GetUserStatus")) {
                            """
                            {
                              "userStatus": {
                                "userTier": { "id": "ultra", "name": "Google AI Ultra" },
                                "cascadeModelConfigData": {
                                  "clientModelConfigs": [
                                    {
                                      "label": "Gemini Carbon",
                                      "modelOrAlias": { "model": "MODEL_CARBON_HIGH" },
                                      "isRecommended": true
                                    }
                                  ]
                                }
                              }
                            }
                            """.trimIndent()
                        } else {
                            "{}"
                        }
                        val b64 = innerJson.encodeToByteArray().toByteString().base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val relayHost = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "demo-mac",
                endpointUrl = "https://antigravity.google.com",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
            )
            val client = AntigravityKmpRpcClient(
                host = relayHost,
                sessionCookie = "SAPISID=test-sapisid",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            try {
                assertEquals(1, client.listRelayInstances().size)
                stateMutex.withLock { failListWith504 = true }
                runCatching { client.listRelayInstances() }
                runCatching { client.listRelayInstances() }
                assertTrue(client.isMetadataSheddingActive(targetUuid = hostUuid))

                // 1. Background refresh stays shed and avoids hitting the congested relay.
                val background = client.fetchModelCatalog(
                    forceRefresh = false,
                    preferCloud = false,
                    userInitiated = false,
                )
                assertFalse(background.isFromLiveServer)
                assertEquals(0, stateMutex.withLock { proxyCalls }, "Background model refresh must stay shed during weak-network recovery")
                assertTrue(client.shedMetadataRpcCount >= 1)

                // 2. Interactive Model sheet open (userInitiated = true) bypasses shedding and returns live Ultra catalog.
                val interactive = client.fetchModelCatalog(
                    forceRefresh = false,
                    preferCloud = false,
                    userInitiated = true,
                )
                assertTrue(interactive.isFromLiveServer)
                assertEquals("Google AI Ultra", interactive.accountPlanDisplayName)
                assertEquals(listOf("Gemini Carbon"), interactive.models.map { it.displayName })
                assertFalse(interactive.models.first().isDisabled)
                assertTrue(stateMutex.withLock { proxyCalls } >= 1)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun backgroundCloudRelayModelCatalogPacesSequentiallyAndBailsOnGetUserStatusTimeout() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "inst-catalog-pace-1"
            val validKey = "AIzaSyD" + "A".repeat(32)
            val stateMutex = kotlinx.coroutines.sync.Mutex()
            var timeoutUserStatus = true
            var inFlight = 0
            var maxInFlight = 0
            val calledMethods = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? io.ktor.http.content.ByteArrayContent)?.bytes() ?: ByteArray(0)
                val bodyText = bodyBytes.decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val method = Regex("""LanguageServerService/([A-Za-z0-9_]+)""").find(bodyText)?.groupValues?.get(1) ?: "unknown"
                        val shouldFail = stateMutex.withLock {
                            calledMethods += method
                            inFlight += 1
                            if (inFlight > maxInFlight) maxInFlight = inFlight
                            timeoutUserStatus && method == "GetUserStatus"
                        }
                        try {
                            kotlinx.coroutines.delay(25L)
                            if (shouldFail) {
                                respond(
                                    content = """[4,"deadline exceeded"]""",
                                    status = HttpStatusCode.GatewayTimeout,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            } else if (method == "GetUserStatus") {
                                val userStatusJson = """
                                {
                                  "userStatus": {
                                    "cascadeModelConfigData": {
                                      "clientModelConfigs": [
                                        {
                                          "label": "Gemini Carbon",
                                          "modelOrAlias": { "model": "MODEL_CARBON" }
                                        }
                                      ]
                                    }
                                  }
                                }
                                """.trimIndent()
                                val b64 = userStatusJson.encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            } else {
                                val b64 = "{}".encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        } finally {
                            stateMutex.withLock { inFlight -= 1 }
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    endpointUrl = "https://antigravity.google.com",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                ),
                sessionCookie = "SAPISID=test-sapisid",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            try {
                assertEquals(1, client.listRelayInstances().size)

                // 1. Background refresh when GetUserStatus times out must bail immediately with zero follow-up RPCs.
                val failed = client.fetchModelCatalog(forceRefresh = false, preferCloud = false, userInitiated = false)
                assertFalse(failed.isFromLiveServer)
                assertEquals(
                    listOf("GetUserStatus"),
                    stateMutex.withLock { calledMethods.toList() },
                    "Timed-out background GetUserStatus must NOT pile on quota/agents/legacy fallback RPCs",
                )

                // 2. Healthy background refresh must pace GetUserStatus -> quota -> agents sequentially (maxInFlight == 1).
                stateMutex.withLock {
                    timeoutUserStatus = false
                    calledMethods.clear()
                    maxInFlight = 0
                }
                val live = client.fetchModelCatalog(forceRefresh = false, preferCloud = false, userInitiated = false)
                assertTrue(live.isFromLiveServer)
                assertEquals(1, stateMutex.withLock { maxInFlight }, "Background Cloud Relay catalog refresh must not fan out in parallel")
                assertEquals(
                    listOf("GetUserStatus", "RetrieveUserQuotaSummary", "GetAllCustomAgentConfigs"),
                    stateMutex.withLock { calledMethods.toList() },
                )
            } finally {
                client.close()
            }
        }
    }
}
