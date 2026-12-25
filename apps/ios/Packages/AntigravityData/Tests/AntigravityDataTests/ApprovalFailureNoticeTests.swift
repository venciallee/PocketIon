import Testing
@testable import AntigravityData

struct ApprovalFailureNoticeTests {
    @Test func finishedMessageKeepsItsOwnEnding() {
        let changed = "The request has just changed. Read it, then tap Allow again."
        #expect(ApprovalFailureNotice.english(changed) == "Submission failed: \(changed)")
        #expect(ApprovalFailureNotice.chinese(changed) == "刚才提交失败：\(changed)")
        #expect(ApprovalFailureNotice.chinese("主机已离线。") == "刚才提交失败：主机已离线。")
    }

    @Test func fragmentGetsTheAdviceToTryAgain() {
        #expect(ApprovalFailureNotice.english("HTTP 500") == "Submission failed: HTTP 500. Please try again.")
        #expect(ApprovalFailureNotice.chinese("HTTP 500") == "刚才提交失败：HTTP 500，请重试")
    }

    @Test func spaceAroundTheReasonIsDropped() {
        #expect(ApprovalFailureNotice.english(" It went away.\n") == "Submission failed: It went away.")
        #expect(ApprovalFailureNotice.english(" HTTP 500 ") == "Submission failed: HTTP 500. Please try again.")
    }
}
