import Foundation

extension AntigravitySessionStore {
    /// Deterministic offline stress fixture containing 6 interactive HTML embeds, 6 decodable H.264 MP4
    /// video clips, 10 high-resolution (`1024x640`) inline images, and 4 dense Markdown tables for
    /// reproducible 60fps scroll & Time Profiler benchmarking (`pocketion://verify/rich-media-stress`).
    public static func makeRichMediaStressVerificationStore() -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        let cid = "stress-rich-media-cascade"
        let now = madeUpNow

        let sampleMp4Data = Data(base64Encoded: RichMediaStressPayload.tinyValidMp4Base64) ?? Data()
        let sampleJpgData = Data(base64Encoded: RichMediaStressPayload.hdCardJpegBase64) ?? Data()

        // Seed 6 interactive HTML embeds, 6 MP4 videos, and 10 high-res images into the embed cache
        for i in 1...6 {
            let htmlUri = "file:///Users/dev/.pocketion/stress/chart-\(i).html"
            store.storeResolvedEmbedInCache(
                ResolvedEmbedResource(
                    uri: htmlUri,
                    normalizedPath: "/Users/dev/.pocketion/stress/chart-\(i).html",
                    mimeType: "text/html",
                    textContent: RichMediaStressPayload.interactiveChartHTML(index: i),
                    binaryData: nil,
                    source: .artifactSnapshot
                )
            )
            let vidUri = "file:///Users/dev/.pocketion/stress/clip-\(i).mp4"
            // Vary trailing harmless padding byte per clip so binaryData lengths & cache keys are distinct.
            var clipBytes = sampleMp4Data
            clipBytes.append(contentsOf: Array(repeating: UInt8(0), count: i * 16))
            store.storeResolvedEmbedInCache(
                ResolvedEmbedResource(
                    uri: vidUri,
                    normalizedPath: "/Users/dev/.pocketion/stress/clip-\(i).mp4",
                    mimeType: "video/mp4",
                    textContent: nil,
                    binaryData: clipBytes,
                    source: .artifactSnapshot
                )
            )
        }

        for i in 1...10 {
            let imgUri = "file:///Users/dev/.pocketion/stress/frame-\(i).jpg"
            var imgBytes = sampleJpgData
            imgBytes.append(contentsOf: Array(repeating: UInt8(0), count: i * 8))
            store.storeResolvedEmbedInCache(
                ResolvedEmbedResource(
                    uri: imgUri,
                    normalizedPath: "/Users/dev/.pocketion/stress/frame-\(i).jpg",
                    mimeType: "image/jpeg",
                    textContent: nil,
                    binaryData: imgBytes,
                    source: .artifactSnapshot
                )
            )
        }

        var steps: [CascadeStep] = []
        var stepIdx = 0
        for round in 1...6 {
            let promptTime = now.addingTimeInterval(Double(-3600 + stepIdx * 15))
            var userImgBytes = sampleJpgData
            userImgBytes.append(contentsOf: Array(repeating: UInt8(0), count: round * 12))
            let userScreenshot = StepMediaAttachment(
                id: "stress-user-shot-\(round)",
                label: "screenshot-\(round).jpg",
                mimeType: "image/jpeg",
                inlineBase64Data: userImgBytes.base64EncodedString(),
                thumbnailBase64Data: nil,
                uri: "file:///Users/dev/.pocketion/stress/user-shot-\(round).jpg"
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: stepIdx,
                    type: .userInput,
                    status: .done,
                    createdAt: promptTime,
                    userInput: "Benchmark batch #\(round): render screenshot attachment, telemetry chart, recorded clip, and HD snapshots.",
                    attachedMedia: [userScreenshot]
                )
            )
            stepIdx += 1

            let imgA = ((round - 1) * 2 % 10) + 1
            let imgB = ((round - 1) * 2 + 1) % 10 + 1
            var markdown = """
            ### Batch #\(round) Multi-Artifact Performance Report

            1. Use shortcut `⌘ + ,` or `⌥ + ⌘ + N` to inspect interactive HTML widget #\(round) (SVG chart & KPI grid):

            <agent-embed src="file:///Users/dev/.pocketion/stress/chart-\(round).html" title="Telemetry Dashboard Batch \(round) Long Title Verification"></agent-embed>

            Recorded capture clip #\(round) (`160x90` H.264 MP4):

            <agent-embed src="file:///Users/dev/.pocketion/stress/clip-\(round).mp4" title="scroll-capture-batch-\(round).mp4"></agent-embed>

            High-resolution visual snapshots (`1024x640` JPEG):

            <agent-embed src="file:///Users/dev/.pocketion/stress/frame-\(imgA).jpg" title="snapshot-\(imgA).jpg"></agent-embed>
            """

            if round <= 4 {
                markdown += """

                <agent-embed src="file:///Users/dev/.pocketion/stress/frame-\(imgB).jpg" title="snapshot-\(imgB).jpg"></agent-embed>

                | Metric / 维度 | Baseline (`v1`) | Current (`v2`) | Notes / 说明 |
                | :--- | :---: | :---: | :--- |
                | Mid-fling FPS (`60Hz`) | `47.5 fps` | `57.3 fps` | `UICollectionView` cell reuse + pooled media |
                | Frame `p95` (`ms`) | `51.7 ms` | `16.7 ms` | Zero `>=50ms` hitch on table & image decode |
                | Summary Push (`@MainActor`) | `79.0 ms` | `0.0 ms` | Deferred `650ms` post-scroll settle cooldown |
                | Live Chat Stream Merge | `134.0 ms` | `0.0 ms` | Coalesced during active drag & deceleration |
                | Table Width Measurement | `72.0 ms` | `0.4 ms` | Cached column widths (`MarkdownTableWidthCache`) |
                | Video Poster Extraction | Repeated `/tmp` | Cached `UIImage` | Zero repeated `AVAssetImageGenerator` work |
                | Inline Image Decode | Sync Main Thread | Async Detached | Off-main-thread `CGImageSource` downsample |
                | HTML Widget Reuse | Blank & Reload | Warm Signature | Preserves rendered `IOSurface` across flings |
                """
            }

            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: stepIdx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: promptTime.addingTimeInterval(4),
                    plannerResponse: PlannerResponsePayload(response: markdown)
                )
            )
            stepIdx += 1
        }

        let stressSummary = CascadeSummary(
            cascadeId: cid,
            title: "Rich-Media Scroll Stress",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/code/ledger-svc",
            status: .done,
            stepCount: steps.count,
            currentStepIndex: steps.count,
            totalSteps: steps.count,
            updatedAt: now,
            statusSubtitle: "Done · \(steps.count) steps",
            isUnread: false,
            originInstanceUuid: store.activeHost.instanceId,
            originHostName: store.activeHost.hostname,
            hasResolvedTitle: true
        )
        store.summaries.insert(stressSummary, at: 0)
        store.stepsByCascadeId[cid] = steps
        store.confirmedServerStepsByCascadeId[cid] = steps
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.currentRoute = .chatAndComposer
        return store
    }

    /// Deterministic offline stress fixture for benchmarking Markdown file preview opening & scrolling
    /// (`pocketion://verify/markdown-preview-stress`): seeds two long technical Markdown files
    /// (full rich doc with Mermaid diagrams + control doc without Mermaid) into the embed cache and
    /// presents them as tappable file rows in a chat reply.
    public static func makeMarkdownPreviewStressVerificationStore() -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        let cid = "stress-markdown-preview-cascade"
        let now = madeUpNow

        let fullUri = "file:///Users/dev/.pocketion/stress/architecture-deep-dive.md"
        let controlUri = "file:///Users/dev/.pocketion/stress/architecture-no-mermaid.md"
        let fullMarkdown = RichMediaStressPayload.longArchitectureMarkdown(includeMermaid: true)
        let controlMarkdown = RichMediaStressPayload.longArchitectureMarkdown(includeMermaid: false)

        store.storeResolvedEmbedInCache(
            ResolvedEmbedResource(
                uri: fullUri,
                normalizedPath: "/Users/dev/.pocketion/stress/architecture-deep-dive.md",
                mimeType: "text/markdown",
                textContent: fullMarkdown,
                binaryData: nil,
                source: .artifactSnapshot
            )
        )
        store.storeResolvedEmbedInCache(
            ResolvedEmbedResource(
                uri: controlUri,
                normalizedPath: "/Users/dev/.pocketion/stress/architecture-no-mermaid.md",
                mimeType: "text/markdown",
                textContent: controlMarkdown,
                binaryData: nil,
                source: .artifactSnapshot
            )
        )

        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                createdAt: now.addingTimeInterval(-30),
                userInput: "Generate the architecture deep dive Markdown report for preview benchmarking."
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                createdAt: now.addingTimeInterval(-10),
                plannerResponse: PlannerResponsePayload(
                    response: """
                    Generated two long Markdown files for preview benchmarking:

                    <agent-embed src="\(fullUri)" title="architecture-deep-dive.md"></agent-embed>
                    <agent-embed src="\(controlUri)" title="architecture-no-mermaid.md"></agent-embed>
                    """
                )
            )
        ]

        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Markdown Preview Stress",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/code/ledger-svc",
            status: .done,
            stepCount: steps.count,
            currentStepIndex: steps.count,
            totalSteps: steps.count,
            updatedAt: now,
            statusSubtitle: "Done · \(steps.count) steps",
            isUnread: false,
            originInstanceUuid: store.activeHost.instanceId,
            originHostName: store.activeHost.hostname,
            hasResolvedTitle: true
        )
        store.summaries.insert(summary, at: 0)
        store.stepsByCascadeId[cid] = steps
        store.confirmedServerStepsByCascadeId[cid] = steps
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.currentRoute = .chatAndComposer
        return store
    }
}

private enum RichMediaStressPayload {
    static func longArchitectureMarkdown(includeMermaid: Bool) -> String {
        var sections: [String] = []
        sections.append("""
        # Protocol 2024–2026 演进全景与源码级原理深度剖析

        > 调研基准时间：2026 年 12 月 24 日
        > 源码分析基准：直接基于 `github.com/protocol-spec` 下 7 个官方最新仓库（`core-spec`、`typescript-sdk` v2、`ext-tasks`、`ext-apps` v2.2.0、`ext-events`、`ext-skills`、`ext-server-card`）的真实规范文档、Schema 与生产级源码。
        """)

        for idx in 1...8 {
            sections.append("""
            ## \(idx). 架构演进第 \(idx) 阶段：从「本地有状态管道」到「云原生无状态基础设施」

            短短两年间，开放协议完成了从内部胶水层到分布式标准的蜕变。回看核心模块 `StreamableHTTPTransport`、`SessionStore`、`JSONRPCMessageRouter`、`OAuthTokenVerifier`、`CapabilityNegotiator` 与 `BackpressureQueue` 的演进主线，可以看到清晰的工程分层：无状态路由、可缓存响应、扩展解耦与零信任鉴权。

            > [!NOTE]
            > 第 \(idx) 节验证要点：检查 `protocolVersion: "2026-07-28"` 握手帧、`Mcp-Session-Id` 响应头、`Last-Event-ID` 断线续传游标，以及 `notifications/progress` 增量流控策略。

            ### \(idx).1 核心链路与状态流转（`2026-07-28` 破立重构）

            1. **传输层解耦**：通过 `POST /rpc` 与按需 `GET /events` SSE 流分离请求与推送，避免长连接绑定单机进程。
            2. **状态外置**：将 `sessionId`、`cursorToken`、`pendingRequests` 与 `negotiatedCapabilities` 全部下沉至外部存储，支持滚动升级与多活切换。
            3. **并发背压**：每个 `TaskWorker` 维护独立令牌桶，结合 `retryAfterMs` 与 `maxInFlight` 防止下游雪崩。
            4. **安全边界**：在 `Authorization: Bearer` 校验之前拒绝未注册的 `Origin` 与 `Host`，严格执行 `PKCE S256` 与受众绑定（`aud`）。

            - 参考实现：`packages/core/src/transport/streamableHttp.ts`（`handlePostRequest`、`attachEventStream`）
            - 校验逻辑：`packages/auth/src/oauth/tokenValidator.ts`（`verifyAudience`、`enforceScope`）
            - 回退策略：`packages/client/src/reconnect/backoffPolicy.ts`（`computeJitterDelay`、`resumeFromCursor`）
            """)

            if includeMermaid {
                let diagram: String
                if idx % 2 == 1 {
                    diagram = """
                    ```mermaid
                    flowchart LR
                      A\(idx)["2024-11-05<br/>初版落地<br/>Stdio + HTTP+SSE<br/>强会话双向流"] --> B\(idx)["2025-03-26<br/>远程化起步<br/>Streamable HTTP<br/>OAuth 2.1 初版"]
                      B\(idx) --> C\(idx)["2025-11-25<br/>无状态扩展<br/>Tasks + Apps<br/>独立事件游标"]
                      C\(idx) --> D\(idx)["2026-07-28<br/>云原生重构<br/>Zero-Trust Mesh<br/>分层能力协商"]
                    ```
                    """
                } else {
                    diagram = """
                    ```mermaid
                    sequenceDiagram
                      participant Client as Client #\(idx)
                      participant Edge as Edge Gateway
                      participant Worker as Stateless Worker
                      participant Store as Session Store
                      Client->>Edge: POST /rpc (initialize, Bearer JWT)
                      Edge->>Worker: Forward + Verified Claims
                      Worker->>Store: Load Capabilities & Cursor
                      Store-->>Worker: Snapshot v\(idx).4
                      Worker-->>Client: 200 OK (Mcp-Session-Id, SSE Upgrade)
                    ```
                    """
                }
                sections.append(diagram)
            }

            sections.append("""
            ### \(idx).2 协议版本横向对比（Stage \(idx)）

            | 维度 / Dimension | `2024-11-05` | `2025-03-26` | `2025-11-25` | `2026-07-28` | 目标 SLA |
            | :--- | :---: | :---: | :---: | :---: | :---: |
            | 传输模型 (`Transport`) | `Stdio + SSE` | `Streamable HTTP` | `Hybrid SSE` | `Stateless HTTP/2` | `99.99%` |
            | 冷启动耗时 (`p95`) | `412 ms` | `285 ms` | `164 ms` | `78 ms` | `< 100 ms` |
            | 断线恢复 (`Last-Event-ID`) | 不支持 | 实验性 | 单机游标 | 全局有序游标 | `0 丢帧` |
            | 鉴权模型 (`Auth`) | 无内置 | `OAuth 2.1` | `RFC 9728` | `Zero-Trust + PKCE` | `100% 校验` |
            | 单节点并发 (`Connections`) | `1,200` | `8,500` | `24,000` | `64,000` | `>= 50,000` |

            ### \(idx).3 关键实现片段（Stage \(idx)）

            ```typescript
            export async function dispatchStage\(idx)Request(
              ctx: TransportContext,
              envelope: JsonRpcRequest,
              cursor: string | null
            ): Promise<DispatchOutcome> {
              const claims = await ctx.verifier.verifyBearer(ctx.headers.authorization);
              if (!claims.scopes.includes("rpc:invoke")) {
                return { status: 403, retryAfterMs: 0, error: "insufficient_scope" };
              }
              const session = await ctx.store.loadOrCreate(claims.subject, cursor);
              const result = await ctx.router.execute(envelope, {
                sessionId: session.id,
                deadlineMs: Math.min(envelope.timeoutMs ?? 15_000, 30_000),
                traceId: ctx.traceId,
              });
              return { status: 200, retryAfterMs: 0, payload: result };
            }
            ```
            """)
        }

        return sections.joined(separator: "\n\n")
    }

    static func interactiveChartHTML(index: Int) -> String {
        let bars = (0..<8).map { i -> String in
            let h = 28 + ((index * 19 + i * 23) % 72)
            let x = 16 + i * 38
            let y = 110 - h
            let fill = (i == 7) ? "#D97757" : "#3B82F6"
            return "<rect x=\"\(x)\" y=\"\(y)\" width=\"24\" height=\"\(h)\" rx=\"4\" fill=\"\(fill)\"/>"
        }.joined()
        return """
        <!doctype html>
        <html><head><meta charset="utf-8"><style>
          body { font-family: -apple-system, sans-serif; padding: 12px; background: #FAF9F5; color: #141413; }
          .grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-bottom: 10px; }
          .card { background: #fff; border: 1px solid rgba(20,20,19,.1); border-radius: 10px; padding: 8px 10px; }
          .k { font-size: 10px; color: #666; text-transform: uppercase; }
          .v { font-size: 18px; font-weight: 700; color: #D97757; }
        </style></head>
        <body>
          <div class="grid">
            <div class="card"><div class="k">Batch #\(index) FPS</div><div class="v">\(54 + (index % 4)).\(index)</div></div>
            <div class="card"><div class="k">Frame p95</div><div class="v">16.7 ms</div></div>
          </div>
          <svg viewBox="0 0 330 120" width="100%" height="100">\(bars)</svg>
        </body></html>
        """
    }

    static let tinyValidMp4Base64: String = [
        "AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAM4bW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAA+gAAQAA",
        "AQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAgAAAmN0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAA+gAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAA",
        "AAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAKAAAABaAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAPoAAAAAAABAAAAAAHb",
        "bWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAAAoAAAAKABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRl",
        "b0hhbmRsZXIAAAABhm1pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAA",
        "AQAAAUZzdGJsAAAAunN0c2QAAAAAAAAAAQAAAKphdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAKAAWgBIAAAASAAAAAAA",
        "AAABFExhdmM2My4xLjEwMSBsaWJ4MjY0AAAAAAAAAAAAAAAAGP//AAAAMGF2Y0MBQsAK/+EAGGdCwAraCjfkwEQAAAMABAAA",
        "AwAoPEiagAEABWjOA5yAAAAAEHBhc3AAAAABAAAAAQAAABRidHJ0AAAAAAAAGFgAAAAAAAAAGHN0dHMAAAAAAAAAAQAAAAUA",
        "AAgAAAAAFHN0c3MAAAAAAAAAAQAAAAEAAAAcc3RzYwAAAAAAAAABAAAAAQAAAAUAAAABAAAAKHN0c3oAAAAAAAAAAAAAAAUA",
        "AAKaAAAAUwAAAAoAAAAKAAAACgAAABRzdGNvAAAAAAAAAAEAAANoAAAAYXVkdGEAAABZbWV0YQAAAAAAAAAhaGRscgAAAAAA",
        "AAAAbWRpcmFwcGwAAAAAAAAAAAAAAAAsaWxzdAAAACSpdG9vAAAAHGRhdGEAAAABAAAAAExhdmY2My4xLjEwMQAAAAhmcmVl",
        "AAADE21kYXQAAAJTBgX//0/cRem95tlIt5Ys2CDZI+7veDI2NCAtIGNvcmUgMTY1IHIzMjIyIGIzNTYwNWEgLSBILjI2NC9N",
        "UEVHLTQgQVZDIGNvZGVjIC0gQ29weWxlZnQgMjAwMy0yMDI1IC0gaHR0cDovL3d3dy52aWRlb2xhbi5vcmcveDI2NC5odG1s",
        "IC0gb3B0aW9uczogY2FiYWM9MCByZWY9MSBkZWJsb2NrPTA6MDowIGFuYWx5c2U9MDowIG1lPWRpYSBzdWJtZT0wIHBzeT0x",
        "IHBzeV9yZD0xLjAwOjAuMDAgbWl4ZWRfcmVmPTAgbWVfcmFuZ2U9MTYgY2hyb21hX21lPTEgdHJlbGxpcz0wIDh4OGRjdD0w",
        "IGNxbT0wIGRlYWR6b25lPTIxLDExIGZhc3RfcHNraXA9MSBjaHJvbWFfcXBfb2Zmc2V0PTAgdGhyZWFkcz0zIGxvb2thaGVh",
        "ZF90aHJlYWRzPTEgc2xpY2VkX3RocmVhZHM9MCBucj0wIGRlY2ltYXRlPTEgaW50ZXJsYWNlZD0wIGJsdXJheV9jb21wYXQ9",
        "MCBjb25zdHJhaW5lZF9pbnRyYT0wIGJmcmFtZXM9MCB3ZWlnaHRwPTAga2V5aW50PTI1MCBrZXlpbnRfbWluPTUgc2NlbmVj",
        "dXQ9MCBpbnRyYV9yZWZyZXNoPTAgcmM9Y3JmIG1idHJlZT0wIGNyZj00MC4wIHFjb21wPTAuNjAgcXBtaW49MCBxcG1heD02",
        "OSBxcHN0ZXA9NCBpcF9yYXRpbz0xLjQwIGFxPTAAgAAAAD9liIQ6EYoABWOAAIAEcAAjJycnJycnJycnXXXXXXXXXXXXXXXX",
        "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXgAAABPQZogEa9b/W/1v9b/W/1v9b/W/1v9b5/P5/P5/P5/P5/P5/P5/P5/P5/P",
        "5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P5/P4AAAAAZBmkASoHsAAAAGQZpgEqB7AAAABkGagBKgew==",
    ].joined()

    static let hdCardJpegBase64: String = [
        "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",
        "SQrQj/q+s7MiKX1c9JCtCP8Aq+s7MiKX1c9JCtCP+r6zsyIpfVz0kK0I/wCr6zsyIpfVz0kK0I/6vrOzIil9XPSQrQj/AKvr",
        "OzIil9XPSQrQj/q+s7MiKX1c9JCtCP8Aq+s7MiKX1c9JCtCP+r6zsyIpfVz0kK0I/wCr6zsyIpfVz0kK0I/6vrOzIil9XPSQ",
        "rQj/AKvrOzIil9XPSQrQj/q+s7MiKX1c9JCtCP8Aq+s7MiKX1c9JCtCP+r6zsyIpfVz0kK0I/wCr6zsyIpfVz0kK0I/6vrOz",
        "Iil9XPSQrQj/AKvrOzIil9XPSQrQj/q+s7MiKX1c9JCtSS1UK/TvM/8APy+53d7vce9xwb34R69UaF5f/p3+/wB7d7vDu8MK",
        "/wDkAWUcAAAAR6wR6HbHZ3Wip1TfzcwBCUwAAAAABYI9YLtrtpc6SZW9zPyAFxMAAAAaErFarQZ8rFarQYyvdJslz4byLZ/a",
        "ZWb1XgBOcwAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADPmob0Z7Qmob0Z7Z1Ho1juvFfWrB7PJz+u+AKLpGv",
        "JR/NWQ15KP5qjW26FZrj9TJWLV9MsV34MprAPMno4AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAklakmztB+49",
        "Hpshb3Yek0ABs2PAAAAEesEeh2x2d1oqdU383MAQlMAAAAAAWCPWC7a7aXOkmVvcz8gBcTAAAAGhKxWq0GfKxWq0GMr3SbJc",
        "+G8i2f2mVm9V4ATnMAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAz5qG9Ge0JqG9Ge2dR6NY7rxX1qwezyc/r",
        "vgCi6RryUfzVkNeSj+ao1tuhWa4/UyVi1fTLFd+DKawDzJ6OAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAJJWp",
        "Js7QfuPR6bIW92HpNAAbNjwAAABHrBHodsdndaKnVN/NzAEJTAAAAAAFgj1gu2u2lzpJlb3M/IAXEwAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAa8lH81ZDXko/mqNbboVmuP1MlYtX0yxXfgymsA8yejgAAAAAAAAAAAAA",
        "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",
        "AAAAAAAP/9k=",
    ].joined()
}
