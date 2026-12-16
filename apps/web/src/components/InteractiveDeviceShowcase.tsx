import { useEffect, useState } from 'react';
import { Check, Pointer, RotateCcw, XCircle } from 'lucide-react';

import iosHomeImg from '@repo/docs/images/screenshots/ios/ue01-agents-home.png';
import iosHomeLightImg from '@repo/docs/images/screenshots/ios/ue01-agents-home-light.png';
import iosDrawerImg from '@repo/docs/images/screenshots/ios/ue01b-sidebar-drawer.png';
import iosSearchImg from '@repo/docs/images/screenshots/ios/ue01c-global-search.png';
import iosAutomationsImg from '@repo/docs/images/screenshots/ios/ue06-automations.png';
import iosChatImg from '@repo/docs/ue/ios/v2-ios-chat.png';
import iosChatLightImg from '@repo/docs/ue/ios/v2-ios-chat-light.png';
import iosChatMenuImg from '@repo/docs/ue/ios/v2-ios-chat-menu.png';
import iosStepsImg from '@repo/docs/ue/ios/v2-ios-steps-tools.png';
import iosQueuedImg from '@repo/docs/ue/ios/v2-ios-queued.png';
import iosAskQuestionImg from '@repo/docs/ue/ios/v2-ios-ask-question.png';
import iosPermissionsImg from '@repo/docs/images/screenshots/ios/ue07b-permissions-preset.png';
import iosOverviewImg from '@repo/docs/ue/ios/v2-ios-artifacts.png';
import iosOverviewLightImg from '@repo/docs/ue/ios/v2-ios-artifacts-light.png';
import iosAddContextImg from '@repo/docs/images/screenshots/ios/ue08-add-context.png';
import iosModelImg from '@repo/docs/images/screenshots/ios/ue09-model-and-mode.png';
import iosPlanImg from '@repo/docs/images/screenshots/ios/ue11-plan-review.png';
import iosDiffImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review.png';
import iosDiffLightImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review-light.png';
import iosSettingsImg from '@repo/docs/images/screenshots/ios/ue15-settings.png';
import iosSettingsLightImg from '@repo/docs/images/screenshots/ios/ue15-settings-light.png';
import iosReviewAsksImg from '@repo/docs/ue/ios/v2-ios-review-asks.png';

import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import androidHomeLightImg from '@repo/docs/images/screenshots/android/ue01-agents-home-light.png';
import androidDrawerImg from '@repo/docs/images/screenshots/android/ue01b-sidebar-drawer.png';
import androidSearchImg from '@repo/docs/images/screenshots/android/ue01c-global-search.png';
import androidAutomationsImg from '@repo/docs/images/screenshots/android/ue06-automations.png';
import androidChatImg from '@repo/docs/ue/android/v2-and-chat.png';
import androidChatMenuImg from '@repo/docs/ue/android/v2-and-chat-menu.png';
import androidStepsImg from '@repo/docs/ue/android/v2-and-steps-tools.png';
import androidQueuedImg from '@repo/docs/ue/android/v2-and-queued.png';
import androidAskQuestionImg from '@repo/docs/ue/android/v2-and-ask-question.png';
import androidPermissionsImg from '@repo/docs/images/screenshots/android/ue07b-permissions-preset.png';
import androidOverviewImg from '@repo/docs/ue/android/v2-and-artifacts.png';
import androidAddContextImg from '@repo/docs/images/screenshots/android/ue08-add-context.png';
import androidModelImg from '@repo/docs/images/screenshots/android/ue09-model-and-mode.png';
import androidPlanImg from '@repo/docs/images/screenshots/android/ue11-plan-review.png';
import androidDiffImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review.png';
import androidDiffLightImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review-light.png';
import androidSettingsImg from '@repo/docs/images/screenshots/android/ue15-settings.png';
import androidSettingsLightImg from '@repo/docs/images/screenshots/android/ue15-settings-light.png';
import androidReviewAsksImg from '@repo/docs/ue/android/v2-and-review-asks.png';

import watchSessionsImg from '@repo/docs/images/screenshots/watch/w01-sessions.png';
import watchDevicesImg from '@repo/docs/images/screenshots/watch/w02-devices.png';
import watchChatImg from '@repo/docs/images/screenshots/watch/w03-chat-stream.png';
import watchChangesImg from '@repo/docs/images/screenshots/watch/w05-changed-files-compact.png';
import watchVoiceImg from '@repo/docs/images/screenshots/watch/w07-voice-input.png';
import watchApprovalImg from '@repo/docs/images/screenshots/watch/w08-approval-notification.png';
import { useI18n } from '../i18n';
import { useTheme } from '../theme';

type PlatformId = 'ios' | 'android' | 'watch';
type SlotIndex = 0 | 1 | 2;

const PLATFORMS: PlatformId[] = ['ios', 'android', 'watch'];

// Retain preloaded Image instances so decoded bitmaps stay warm in memory for 0ms switches
const PRELOADED_CACHE = new Map<string, HTMLImageElement>();

function isImageReady(url: string): boolean {
  const cached = PRELOADED_CACHE.get(url);
  return Boolean(cached && cached.complete && cached.naturalWidth > 0);
}

function preloadAndDecode(urls: string[]) {
  if (typeof window === 'undefined') return;
  for (const url of urls) {
    if (PRELOADED_CACHE.has(url)) continue;
    const img = new Image();
    img.decoding = 'async';
    img.src = url;
    PRELOADED_CACHE.set(url, img);
    if (typeof img.decode === 'function') {
      img.decode().catch(() => {
        // Ignore offscreen decode rejections on browsers that defer decode
      });
    }
  }
}

interface Hotspot {
  id: string;
  label: string;
  left: string;
  top: string;
  width: string;
  height: string;
  target?: string;
  action?: 'approve' | 'deny';
  subtle?: boolean;
}

interface ScreenNode {
  src: string;
  lightSrc?: string;
  labelEn: string;
  labelZh: string;
  decisionTop?: string;
  hotspots: Hotspot[];
}

interface SlotMeta {
  defaultScreen: string;
  lightDefaultScreen?: string;
  tabEn: string;
  tabZh: string;
  lightTabEn?: string;
  lightTabZh?: string;
}

const PLATFORM_SLOTS: Record<PlatformId, [SlotMeta, SlotMeta, SlotMeta]> = {
  ios: [
    {
      defaultScreen: 'drawer',
      lightDefaultScreen: 'diff',
      tabEn: 'Sidebar',
      tabZh: '抽屉',
      lightTabEn: 'Changes',
      lightTabZh: '代码改动',
    },
    { defaultScreen: 'home', tabEn: 'Home', tabZh: '首页' },
    { defaultScreen: 'chat', tabEn: 'Chat', tabZh: '会话页' },
  ],
  android: [
    {
      defaultScreen: 'drawer',
      lightDefaultScreen: 'diff',
      tabEn: 'Sidebar',
      tabZh: '抽屉',
      lightTabEn: 'Changes',
      lightTabZh: '代码改动',
    },
    { defaultScreen: 'home', tabEn: 'Home', tabZh: '首页' },
    { defaultScreen: 'chat', tabEn: 'Chat', tabZh: '会话页' },
  ],
  watch: [
    { defaultScreen: 'sessions', tabEn: 'Sessions', tabZh: '会话列表' },
    { defaultScreen: 'approval', tabEn: 'Approval', tabZh: '手表审批' },
    { defaultScreen: 'chat', tabEn: 'Progress', tabZh: '运行进度' },
  ],
};

const IOS_SCREENS: Record<string, ScreenNode> = {
  chat: {
    src: iosChatImg,
    lightSrc: iosChatLightImg,
    labelEn: 'iOS · Chat & Approval',
    labelZh: 'iOS · 会话与审批',
    decisionTop: '81.5%',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'chatMenu' },
      { id: 'steps', label: 'Worked for 2m 41s → Steps', left: '3%', top: '50.8%', width: '38%', height: '3.6%', target: 'steps' },
      { id: 'deny', label: 'Deny Command', left: '7%', top: '81.2%', width: '27%', height: '6.2%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '35.5%', top: '81.2%', width: '57.5%', height: '6.2%', action: 'approve' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '90.8%', width: '11.5%', height: '5.6%', target: 'addContext' },
      { id: 'composer-queue', label: 'Queue Follow-up', left: '15.5%', top: '90.8%', width: '69%', height: '5.6%', target: 'queued' },
    ],
  },
  chatMenu: {
    src: iosChatMenuImg,
    labelEn: 'iOS · Chat Menu',
    labelZh: 'iOS · 会话菜单',
    hotspots: [
      { id: 'scrim-left', label: 'Close Menu', left: '0%', top: '0%', width: '32%', height: '100%', target: 'chat', subtle: true },
      { id: 'scrim-bottom', label: 'Close Menu', left: '32%', top: '55.5%', width: '68%', height: '44.5%', target: 'chat', subtle: true },
      { id: 'close', label: 'Close Menu', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'chat' },
      { id: 'artifacts', label: 'Artifacts (+128 -14)', left: '33%', top: '13%', width: '64%', height: '6.5%', target: 'overview' },
    ],
  },
  steps: {
    src: iosStepsImg,
    labelEn: 'iOS · Process Steps',
    labelZh: 'iOS · 执行步骤',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'chatMenu' },
      { id: 'collapse', label: 'Collapse Steps', left: '3%', top: '53.5%', width: '34%', height: '3.6%', target: 'chat' },
      { id: 'diff', label: 'Edited ratelimit.go (+96 -4)', left: '5%', top: '63.5%', width: '91%', height: '3.6%', target: 'diff' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '90.8%', width: '11.5%', height: '5.6%', target: 'addContext' },
      { id: 'composer-queue', label: 'Queue Follow-up', left: '15.5%', top: '90.8%', width: '69%', height: '5.6%', target: 'queued' },
    ],
  },
  queued: {
    src: iosQueuedImg,
    labelEn: 'iOS · Queued Messages',
    labelZh: 'iOS · 排队消息',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'chatMenu' },
      { id: 'send-now', label: 'Send Now → Chat', left: '79%', top: '85.8%', width: '18%', height: '3.6%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '90.8%', width: '11.5%', height: '5.6%', target: 'addContext' },
    ],
  },
  askQuestion: {
    src: iosAskQuestionImg,
    labelEn: 'iOS · Agent Question',
    labelZh: 'iOS · 智能体提问',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'chatMenu' },
      { id: 'submit', label: 'Submit Answer → Chat', left: '7%', top: '81.2%', width: '86%', height: '6.2%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '90.8%', width: '11.5%', height: '5.6%', target: 'addContext' },
    ],
  },
  home: {
    src: iosHomeImg,
    lightSrc: iosHomeLightImg,
    labelEn: 'iOS · Home',
    labelZh: 'iOS · 首页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '3%', top: '7.5%', width: '13%', height: '6%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '84%', top: '7.5%', width: '13%', height: '6%', target: 'search' },
      { id: 'approve-all', label: 'One-Tap Approve All', left: '69%', top: '20.5%', width: '27%', height: '4%', target: 'reviewAsks' },
      { id: 'approval-plan', label: 'Review Implementation Plan', left: '4%', top: '25.2%', width: '92%', height: '6.8%', target: 'plan' },
      { id: 'approval-chat', label: 'Approve Command → Chat', left: '4%', top: '32%', width: '92%', height: '6.8%', target: 'chat' },
      { id: 'running', label: 'Running Session → Steps', left: '4%', top: '48%', width: '92%', height: '7%', target: 'steps' },
      { id: 'add-context', label: 'Add Context', left: '5%', top: '89.5%', width: '11.5%', height: '4.8%', target: 'addContext' },
      { id: 'model', label: 'Choose Model', left: '17%', top: '89.5%', width: '32.5%', height: '4.8%', target: 'model' },
    ],
  },
  reviewAsks: {
    src: iosReviewAsksImg,
    labelEn: 'iOS · One-Tap Approve All',
    labelZh: 'iOS · 一键全部批准',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '85.5%', top: '6.5%', width: '12%', height: '5.5%', target: 'search' },
      { id: 'approve-all', label: 'Back to Home', left: '65%', top: '23%', width: '30.5%', height: '4.2%', target: 'home' },
      { id: 'approve-row', label: 'Open Command Approval', left: '4%', top: '28%', width: '92%', height: '7.2%', target: 'chat' },
      { id: 'question-row', label: 'Answer Agent Question', left: '4%', top: '49%', width: '92%', height: '7%', target: 'askQuestion' },
      { id: 'running-row', label: 'Running Session → Steps', left: '4%', top: '67.5%', width: '92%', height: '6.8%', target: 'steps' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '90.8%', width: '11.5%', height: '5.6%', target: 'addContext' },
    ],
  },
  drawer: {
    src: iosDrawerImg,
    labelEn: 'iOS · Sidebar',
    labelZh: 'iOS · 抽屉',
    hotspots: [
      { id: 'search', label: 'Search', left: '65%', top: '8%', width: '12%', height: '5%', target: 'search' },
      { id: 'new-chat', label: 'New Conversation', left: '3%', top: '14%', width: '75%', height: '5.2%', target: 'home' },
      { id: 'automations', label: 'Automations', left: '3%', top: '20%', width: '75%', height: '5.2%', target: 'automations' },
      { id: 'session', label: 'Open Conversation', left: '3%', top: '58.5%', width: '76%', height: '5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '90.5%', width: '76%', height: '5.5%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '81%', top: '0%', width: '19%', height: '100%', target: 'home', subtle: true },
    ],
  },
  overview: {
    src: iosOverviewImg,
    lightSrc: iosOverviewLightImg,
    labelEn: 'iOS · Artifacts',
    labelZh: 'iOS · 对话产物',
    hotspots: [
      { id: 'scrim', label: 'Back to Chat', left: '0%', top: '0%', width: '100%', height: '10%', target: 'chat', subtle: true },
      { id: 'done', label: 'Done', left: '74.5%', top: '13.5%', width: '20%', height: '4.8%', target: 'chat' },
      { id: 'plan', label: 'Implementation Plan', left: '5%', top: '35.5%', width: '90%', height: '7%', target: 'plan' },
      { id: 'diff', label: 'Review All Code Changes (+128 -14)', left: '5%', top: '54%', width: '90%', height: '32.5%', target: 'diff' },
    ],
  },
  diff: {
    src: iosDiffImg,
    lightSrc: iosDiffLightImg,
    labelEn: 'iOS · Code Changes',
    labelZh: 'iOS · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '8%', width: '12.5%', height: '5.5%', target: 'chat' },
    ],
  },
  plan: {
    src: iosPlanImg,
    labelEn: 'iOS · Plan Review',
    labelZh: 'iOS · 计划确认',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '8%', width: '12.5%', height: '5.5%', target: 'chat' },
      { id: 'proceed', label: 'Approve Plan', left: '3%', top: '88%', width: '94%', height: '6.5%', target: 'chat' },
    ],
  },
  automations: {
    src: iosAutomationsImg,
    labelEn: 'iOS · Automations',
    labelZh: 'iOS · 定时任务',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '3%', top: '7.5%', width: '13%', height: '5.8%', target: 'drawer' },
    ],
  },
  settings: {
    src: iosSettingsImg,
    lightSrc: iosSettingsLightImg,
    labelEn: 'iOS · Settings',
    labelZh: 'iOS · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '3%', top: '7.5%', width: '12.5%', height: '5.5%', target: 'drawer' },
      { id: 'permissions', label: 'Permissions', left: '4%', top: '44.5%', width: '92%', height: '6.2%', target: 'permissions' },
    ],
  },
  search: {
    src: iosSearchImg,
    labelEn: 'iOS · Search',
    labelZh: 'iOS · 搜索',
    hotspots: [
      { id: 'close', label: 'Close Search', left: '85%', top: '8.5%', width: '12%', height: '5.5%', target: 'home' },
      { id: 'result', label: 'Open Session', left: '4%', top: '19%', width: '92%', height: '49%', target: 'chat' },
    ],
  },
  addContext: {
    src: iosAddContextImg,
    labelEn: 'iOS · Add Context',
    labelZh: 'iOS · 添加上下文',
    hotspots: [
      { id: 'dismiss', label: 'Close Menu', left: '0%', top: '0%', width: '100%', height: '43%', target: 'home', subtle: true },
      { id: 'pick', label: 'Attach Files or Context', left: '3.5%', top: '44%', width: '68%', height: '34%', target: 'chat' },
      { id: 'model', label: 'Choose Model', left: '18.5%', top: '88%', width: '28%', height: '5%', target: 'model' },
      { id: 'perms', label: 'Approval Mode', left: '51%', top: '88%', width: '30%', height: '5%', target: 'permissions' },
    ],
  },
  model: {
    src: iosModelImg,
    labelEn: 'iOS · Choose Model',
    labelZh: 'iOS · 选择模型',
    hotspots: [
      { id: 'dismiss', label: 'Close', left: '0%', top: '0%', width: '100%', height: '20%', target: 'home', subtle: true },
      { id: 'done', label: 'Done', left: '79.5%', top: '22.8%', width: '17%', height: '5%', target: 'home' },
      { id: 'pick', label: 'Select Model', left: '4%', top: '38%', width: '92%', height: '52%', target: 'chat', subtle: true },
    ],
  },
  permissions: {
    src: iosPermissionsImg,
    labelEn: 'iOS · Approval Mode',
    labelZh: 'iOS · 审批模式',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '38%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Mode', left: '16%', top: '43%', width: '80%', height: '28%', target: 'chat', subtle: true },
      { id: 'model', label: 'Choose Model', left: '18.5%', top: '88%', width: '28%', height: '5%', target: 'model' },
    ],
  },
};

const ANDROID_SCREENS: Record<string, ScreenNode> = {
  home: {
    src: androidHomeImg,
    lightSrc: androidHomeLightImg,
    labelEn: 'Android · Home',
    labelZh: 'Android · 首页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '3%', top: '5.5%', width: '13%', height: '5%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '84%', top: '5.5%', width: '13%', height: '5%', target: 'search' },
      { id: 'approve-all', label: 'One-Tap Approve All', left: '71.5%', top: '45.5%', width: '24.5%', height: '4%', target: 'reviewAsks' },
      { id: 'approval-plan', label: 'Review Implementation Plan', left: '4%', top: '50.5%', width: '92%', height: '7.8%', target: 'plan' },
      { id: 'approval-chat', label: 'Approve Command → Chat', left: '4%', top: '58.5%', width: '92%', height: '7.8%', target: 'chat' },
      { id: 'running', label: 'Running Session → Steps', left: '4%', top: '75%', width: '92%', height: '8%', target: 'steps' },
      { id: 'add-context', label: 'Add Context', left: '4.5%', top: '90.5%', width: '11%', height: '6%', target: 'addContext' },
      { id: 'composer-model', label: 'Composer → Choose Model', left: '16%', top: '90.5%', width: '67%', height: '6%', target: 'model' },
    ],
  },
  reviewAsks: {
    src: androidReviewAsksImg,
    labelEn: 'Android · One-Tap Approve All',
    labelZh: 'Android · 一键全部批准',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2%', top: '4.2%', width: '11%', height: '5.6%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'search' },
      { id: 'approve-all', label: 'Back to Home', left: '64.5%', top: '19.8%', width: '31.5%', height: '4.4%', target: 'home' },
      { id: 'approve-row', label: 'Open Command Approval', left: '3%', top: '25.5%', width: '94%', height: '7.6%', target: 'chat' },
      { id: 'question-row', label: 'Answer Agent Question', left: '3%', top: '50.2%', width: '94%', height: '7.6%', target: 'askQuestion' },
      { id: 'running-row', label: 'Running Session → Steps', left: '3%', top: '70.2%', width: '94%', height: '7.6%', target: 'steps' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '92.2%', width: '11.5%', height: '6%', target: 'addContext' },
    ],
  },
  chat: {
    src: androidChatImg,
    labelEn: 'Android · Chat & Approval',
    labelZh: 'Android · 会话与审批',
    decisionTop: '83.5%',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '4.2%', width: '10.5%', height: '5.6%', target: 'home' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'chatMenu' },
      { id: 'steps', label: 'Worked for 2m 41s → Steps', left: '3%', top: '51.5%', width: '38%', height: '3.6%', target: 'steps' },
      { id: 'deny', label: 'Deny Command', left: '6.5%', top: '83.2%', width: '29.5%', height: '5.5%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '37.5%', top: '83.2%', width: '56%', height: '5.5%', action: 'approve' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '92.2%', width: '11.5%', height: '6%', target: 'addContext' },
      { id: 'composer-queue', label: 'Queue Follow-up', left: '15.5%', top: '92.2%', width: '69%', height: '6%', target: 'queued' },
    ],
  },
  chatMenu: {
    src: androidChatMenuImg,
    labelEn: 'Android · Chat Menu',
    labelZh: 'Android · 会话菜单',
    hotspots: [
      { id: 'scrim-left', label: 'Close Menu', left: '0%', top: '0%', width: '39%', height: '100%', target: 'chat', subtle: true },
      { id: 'scrim-bottom', label: 'Close Menu', left: '39%', top: '53.5%', width: '61%', height: '46.5%', target: 'chat', subtle: true },
      { id: 'close', label: 'Close Menu', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'chat' },
      { id: 'artifacts', label: 'Artifacts (+128 -14)', left: '40%', top: '10%', width: '57%', height: '6.8%', target: 'overview' },
    ],
  },
  steps: {
    src: androidStepsImg,
    labelEn: 'Android · Process Steps',
    labelZh: 'Android · 执行步骤',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '4.2%', width: '10.5%', height: '5.6%', target: 'home' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'chatMenu' },
      { id: 'collapse', label: 'Collapse Steps', left: '3%', top: '52.2%', width: '34%', height: '3.6%', target: 'chat' },
      { id: 'diff', label: 'Edited ratelimit.go (+96 -4)', left: '5%', top: '63.2%', width: '91%', height: '3.6%', target: 'diff' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '92.2%', width: '11.5%', height: '6%', target: 'addContext' },
      { id: 'composer-queue', label: 'Queue Follow-up', left: '15.5%', top: '92.2%', width: '69%', height: '6%', target: 'queued' },
    ],
  },
  queued: {
    src: androidQueuedImg,
    labelEn: 'Android · Queued Messages',
    labelZh: 'Android · 排队消息',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '4.2%', width: '10.5%', height: '5.6%', target: 'home' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'chatMenu' },
      { id: 'send-now', label: 'Send Now → Chat', left: '79%', top: '87%', width: '18%', height: '3.6%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '92.2%', width: '11.5%', height: '6%', target: 'addContext' },
    ],
  },
  askQuestion: {
    src: androidAskQuestionImg,
    labelEn: 'Android · Agent Question',
    labelZh: 'Android · 智能体提问',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '4.2%', width: '10.5%', height: '5.6%', target: 'home' },
      { id: 'menu', label: 'More Menu (Artifacts +128 -14)', left: '87%', top: '4.2%', width: '11%', height: '5.6%', target: 'chatMenu' },
      { id: 'submit', label: 'Submit Answer → Chat', left: '6.5%', top: '83.2%', width: '87%', height: '5.5%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '3.5%', top: '92.2%', width: '11.5%', height: '6%', target: 'addContext' },
    ],
  },
  drawer: {
    src: androidDrawerImg,
    labelEn: 'Android · Sidebar',
    labelZh: 'Android · 抽屉',
    hotspots: [
      { id: 'search', label: 'Search', left: '70%', top: '6%', width: '11.5%', height: '5%', target: 'search' },
      { id: 'new-chat', label: 'New Conversation', left: '3%', top: '12.5%', width: '49%', height: '6.2%', target: 'home' },
      { id: 'automations', label: 'Automations', left: '3%', top: '20%', width: '78%', height: '5.5%', target: 'automations' },
      { id: 'session', label: 'Open Conversation', left: '3%', top: '59.2%', width: '78%', height: '5.6%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '91.5%', width: '78%', height: '6.5%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '84%', top: '0%', width: '16%', height: '100%', target: 'home', subtle: true },
    ],
  },
  overview: {
    src: androidOverviewImg,
    labelEn: 'Android · Artifacts',
    labelZh: 'Android · 对话产物',
    hotspots: [
      { id: 'scrim', label: 'Back to Chat', left: '0%', top: '0%', width: '100%', height: '6.5%', target: 'chat', subtle: true },
      { id: 'close', label: 'Close', left: '84%', top: '10.2%', width: '12%', height: '5.2%', target: 'chat' },
      { id: 'plan', label: 'Implementation Plan', left: '3%', top: '34%', width: '94%', height: '7.2%', target: 'plan' },
      { id: 'diff', label: 'Code Changes (+128 -14)', left: '3%', top: '53.5%', width: '94%', height: '36%', target: 'diff' },
    ],
  },
  diff: {
    src: androidDiffImg,
    lightSrc: androidDiffLightImg,
    labelEn: 'Android · Code Changes',
    labelZh: 'Android · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6%', width: '12%', height: '5%', target: 'chat' },
    ],
  },
  plan: {
    src: androidPlanImg,
    labelEn: 'Android · Plan Review',
    labelZh: 'Android · 计划确认',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6%', width: '12%', height: '5%', target: 'chat' },
      { id: 'proceed', label: 'Approve Plan', left: '3.5%', top: '89.5%', width: '93%', height: '6.8%', target: 'chat' },
    ],
  },
  automations: {
    src: androidAutomationsImg,
    labelEn: 'Android · Automations',
    labelZh: 'Android · 定时任务',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '6%', width: '12%', height: '5%', target: 'drawer' },
    ],
  },
  settings: {
    src: androidSettingsImg,
    lightSrc: androidSettingsLightImg,
    labelEn: 'Android · Settings',
    labelZh: 'Android · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '6%', width: '12%', height: '5%', target: 'drawer' },
      { id: 'permissions', label: 'Permissions', left: '3.5%', top: '45.5%', width: '93%', height: '6.5%', target: 'permissions' },
    ],
  },
  search: {
    src: androidSearchImg,
    labelEn: 'Android · Search',
    labelZh: 'Android · 搜索',
    hotspots: [
      { id: 'scrim', label: 'Close Search', left: '0%', top: '0%', width: '100%', height: '15%', target: 'home', subtle: true },
      { id: 'close', label: 'Back', left: '5%', top: '19%', width: '12%', height: '6%', target: 'home' },
      { id: 'result', label: 'Open Session', left: '4%', top: '29.5%', width: '92%', height: '58%', target: 'chat' },
    ],
  },
  addContext: {
    src: androidAddContextImg,
    labelEn: 'Android · Add Context',
    labelZh: 'Android · 添加上下文',
    hotspots: [
      { id: 'scrim', label: 'Close Sheet', left: '0%', top: '0%', width: '100%', height: '24%', target: 'home', subtle: true },
      { id: 'close', label: 'Close', left: '84%', top: '28%', width: '12%', height: '5%', target: 'home' },
      { id: 'pick', label: 'Attach Files or Context', left: '3%', top: '34.5%', width: '94%', height: '49.5%', target: 'chat' },
      { id: 'perms', label: 'Approval Mode', left: '3%', top: '89.5%', width: '94%', height: '6.5%', target: 'permissions' },
    ],
  },
  model: {
    src: androidModelImg,
    labelEn: 'Android · Choose Model',
    labelZh: 'Android · 选择模型',
    hotspots: [
      { id: 'done', label: 'Done', left: '80%', top: '3.5%', width: '17%', height: '5%', target: 'home' },
      { id: 'pick', label: 'Select Model', left: '4%', top: '27%', width: '92%', height: '56%', target: 'chat', subtle: true },
    ],
  },
  permissions: {
    src: androidPermissionsImg,
    labelEn: 'Android · Approval Mode',
    labelZh: 'Android · 审批模式',
    hotspots: [
      { id: 'scrim', label: 'Close', left: '0%', top: '0%', width: '100%', height: '49%', target: 'home', subtle: true },
      { id: 'close', label: 'Close', left: '84%', top: '53.5%', width: '12%', height: '5.5%', target: 'home' },
      { id: 'pick', label: 'Select Mode', left: '3%', top: '62%', width: '94%', height: '25%', target: 'home', subtle: true },
    ],
  },
};

const WATCH_SCREENS: Record<string, ScreenNode> = {
  approval: {
    src: watchApprovalImg,
    labelEn: 'Apple Watch · Approval',
    labelZh: 'Apple Watch · 手表审批',
    hotspots: [
      { id: 'deny', label: 'Deny → Sessions', left: '8%', top: '65%', width: '30%', height: '12%', target: 'sessions' },
      { id: 'details', label: 'On iPhone → Code Changes', left: '43%', top: '65%', width: '48%', height: '12%', target: 'changes' },
      { id: 'allow', label: 'Hold to Allow → Sessions', left: '7%', top: '79%', width: '86%', height: '16.5%', target: 'sessions' },
    ],
  },
  sessions: {
    src: watchSessionsImg,
    labelEn: 'Apple Watch · Sessions',
    labelZh: 'Apple Watch · 会话列表',
    hotspots: [
      { id: 'devices', label: 'Connected Computers', left: '7%', top: '14%', width: '57%', height: '12.5%', target: 'devices' },
      { id: 'voice', label: 'Voice Input', left: '76%', top: '13.5%', width: '17%', height: '13.5%', target: 'voice' },
      { id: 'approval', label: 'Rate Limiter → Approve', left: '4.5%', top: '29%', width: '91%', height: '22%', target: 'approval' },
      { id: 'chat', label: 'Progress', left: '4.5%', top: '53.5%', width: '91%', height: '21.5%', target: 'chat' },
      { id: 'changes', label: 'Code Changes', left: '4.5%', top: '77.5%', width: '91%', height: '21%', target: 'changes' },
    ],
  },
  changes: {
    src: watchChangesImg,
    labelEn: 'Apple Watch · Code Changes',
    labelZh: 'Apple Watch · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Approval', left: '7%', top: '8.5%', width: '17%', height: '14%', target: 'approval' },
      { id: 'reviewed', label: 'Mark Reviewed → Sessions', left: '7%', top: '79%', width: '86%', height: '16.5%', target: 'sessions' },
    ],
  },
  devices: {
    src: watchDevicesImg,
    labelEn: 'Apple Watch · Computers',
    labelZh: 'Apple Watch · 已连电脑',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '7%', top: '8.5%', width: '17%', height: '14%', target: 'sessions' },
      { id: 'pick', label: 'Select Device', left: '5%', top: '24%', width: '90%', height: '70%', target: 'sessions', subtle: true },
    ],
  },
  voice: {
    src: watchVoiceImg,
    labelEn: 'Apple Watch · Voice Input',
    labelZh: 'Apple Watch · 语音输入',
    hotspots: [
      { id: 'cancel', label: 'Cancel → Sessions', left: '25%', top: '77%', width: '22%', height: '18%', target: 'sessions' },
      { id: 'send', label: 'Send → Progress', left: '53%', top: '77%', width: '22%', height: '18%', target: 'chat' },
    ],
  },
  chat: {
    src: watchChatImg,
    labelEn: 'Apple Watch · Progress',
    labelZh: 'Apple Watch · 运行进度',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '7%', top: '8.5%', width: '17%', height: '14%', target: 'sessions' },
      { id: 'voice', label: 'Voice Reply', left: '78%', top: '81%', width: '18%', height: '15%', target: 'voice' },
      { id: 'changes', label: 'Changed Files (+128 -14)', left: '6%', top: '89.5%', width: '64%', height: '10%', target: 'changes' },
    ],
  },
};

const PLATFORM_SCREENS: Record<PlatformId, Record<string, ScreenNode>> = {
  ios: IOS_SCREENS,
  android: ANDROID_SCREENS,
  watch: WATCH_SCREENS,
};

const PRIORITY_PRELOAD_URLS = [
  iosDiffLightImg,
  iosHomeLightImg,
  iosChatLightImg,
  iosChatMenuImg,
  androidDrawerImg,
  androidHomeImg,
  androidChatImg,
  androidChatMenuImg,
  androidDiffLightImg,
  androidHomeLightImg,
  watchSessionsImg,
  watchApprovalImg,
  watchChatImg,
];

const SECONDARY_PRELOAD_URLS = [
  iosSearchImg,
  iosAutomationsImg,
  iosPermissionsImg,
  iosOverviewImg,
  iosOverviewLightImg,
  iosStepsImg,
  iosQueuedImg,
  iosAskQuestionImg,
  iosAddContextImg,
  iosModelImg,
  iosPlanImg,
  iosDiffImg,
  iosSettingsImg,
  iosSettingsLightImg,
  iosReviewAsksImg,
  androidSearchImg,
  androidAutomationsImg,
  androidPermissionsImg,
  androidOverviewImg,
  androidStepsImg,
  androidQueuedImg,
  androidAskQuestionImg,
  androidAddContextImg,
  androidModelImg,
  androidPlanImg,
  androidDiffImg,
  androidSettingsImg,
  androidSettingsLightImg,
  androidReviewAsksImg,
  watchDevicesImg,
  watchChangesImg,
  watchVoiceImg,
];

function DeviceSkeleton({ isLight, isWatch }: { isLight: boolean; isWatch?: boolean }) {
  const bg = isLight ? 'bg-[#F5F7FA]' : 'bg-[#0D1017]';
  const pulse = isLight ? 'bg-[#E2E8F0]' : 'bg-white/[0.08]';
  const card = isLight ? 'bg-white border-[#E2E8F0]' : 'bg-white/[0.04] border-white/[0.06]';

  if (isWatch) {
    return (
      <div
        aria-hidden="true"
        className={`absolute inset-0 flex flex-col justify-between p-4 ${bg}`}
      >
        <div className="flex items-center justify-between">
          <div className={`h-3.5 w-14 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-3.5 w-8 animate-pulse rounded-full ${pulse}`} />
        </div>
        <div className={`space-y-2 rounded-2xl border p-3 ${card}`}>
          <div className={`h-3 w-3/4 animate-pulse rounded ${pulse}`} />
          <div className={`h-2.5 w-1/2 animate-pulse rounded ${pulse}`} />
        </div>
        <div className="space-y-2">
          <div className={`h-7 w-full animate-pulse rounded-full ${pulse}`} />
          <div className={`h-6 w-full animate-pulse rounded-full ${pulse} opacity-60`} />
        </div>
      </div>
    );
  }

  return (
    <div
      aria-hidden="true"
      className={`absolute inset-0 flex flex-col justify-between p-4 ${bg}`}
    >
      {/* Top status + nav bar */}
      <div className="space-y-4">
        <div className="flex items-center justify-between pt-1">
          <div className={`h-2.5 w-8 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-4 w-16 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-2.5 w-10 animate-pulse rounded-full ${pulse}`} />
        </div>
        <div className="flex items-center justify-between pt-2">
          <div className={`h-6 w-6 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-5 w-24 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-6 w-6 animate-pulse rounded-full ${pulse}`} />
        </div>
      </div>

      {/* Middle content cards */}
      <div className="space-y-3">
        <div className={`space-y-2 rounded-2xl border p-3.5 ${card}`}>
          <div className={`h-3 w-2/3 animate-pulse rounded ${pulse}`} />
          <div className={`h-2.5 w-1/2 animate-pulse rounded ${pulse} opacity-75`} />
        </div>
        <div className={`space-y-2.5 rounded-2xl border p-3.5 ${card}`}>
          <div className={`h-3 w-1/2 animate-pulse rounded ${pulse}`} />
          <div className={`h-2 w-full animate-pulse rounded-full ${pulse} opacity-75`} />
          <div className="grid grid-cols-2 gap-2 pt-1">
            <div className={`h-7 animate-pulse rounded-lg ${pulse} opacity-70`} />
            <div className={`h-7 animate-pulse rounded-lg ${pulse}`} />
          </div>
        </div>
      </div>

      {/* Bottom composer bar */}
      <div className={`space-y-2 rounded-2xl border p-3 ${card}`}>
        <div className={`h-3 w-3/4 animate-pulse rounded ${pulse} opacity-75`} />
        <div className="flex items-center justify-between pt-1">
          <div className={`h-4 w-20 animate-pulse rounded-full ${pulse}`} />
          <div className={`h-6 w-6 animate-pulse rounded-full ${pulse}`} />
        </div>
      </div>
    </div>
  );
}

function InteractiveScreen({
  screen,
  preferLightScreen,
  isWatch,
  onNavigate,
  onDecision,
  decision,
  onClearDecision,
  showHotspots,
  isZh,
  frameClass,
  imgClass,
}: {
  screen: ScreenNode;
  preferLightScreen: boolean;
  isWatch?: boolean;
  onNavigate: (target: string) => void;
  onDecision?: (decision: 'approve' | 'deny') => void;
  decision?: 'approve' | 'deny' | null;
  onClearDecision?: () => void;
  showHotspots: boolean;
  isZh: boolean;
  frameClass: string;
  imgClass: string;
}) {
  const usesLightAsset = Boolean(preferLightScreen && screen.lightSrc);
  const activeSrc = usesLightAsset && screen.lightSrc ? screen.lightSrc : screen.src;
  const [loadedSrc, setLoadedSrc] = useState<string>(() =>
    isImageReady(activeSrc) ? activeSrc : '',
  );

  const isLoaded = loadedSrc === activeSrc || isImageReady(activeSrc);

  return (
    <div className={`group/device ${frameClass}`}>
      <div
        className={`relative overflow-hidden rounded-[inherit] ${
          usesLightAsset ? 'bg-[#F4F5F7]' : 'bg-[#08090A]'
        }`}
      >
        {!isLoaded && <DeviceSkeleton isLight={usesLightAsset} isWatch={isWatch} />}

        <img
          src={activeSrc}
          alt={screen.labelEn}
          loading="eager"
          decoding="async"
          onLoad={() => setLoadedSrc(activeSrc)}
          className={`relative block select-none object-cover transition-opacity duration-200 ${
            isLoaded ? 'opacity-100' : 'opacity-0'
          } ${imgClass}`}
          draggable={false}
        />

        {screen.hotspots.map((spot) => (
          <button
            key={spot.id}
            type="button"
            title={spot.label}
            aria-label={spot.label}
            onClick={() => {
              if (spot.action && onDecision) {
                onDecision(spot.action);
              } else if (spot.target) {
                onNavigate(spot.target);
              }
            }}
            style={{
              left: spot.left,
              top: spot.top,
              width: spot.width,
              height: spot.height,
              WebkitTapHighlightColor: 'transparent',
            }}
            className={`absolute cursor-pointer touch-manipulation rounded-lg transition-colors active:bg-[#8EB4FF]/30 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8EB4FF] ${
              spot.subtle
                ? 'hover:bg-white/5'
                : showHotspots
                  ? 'bg-[#8EB4FF]/15 ring-1 ring-[#8EB4FF]/70 hover:bg-[#8EB4FF]/25'
                  : 'group-hover/device:ring-1 group-hover/device:ring-[#8EB4FF]/35 hover:bg-[#8EB4FF]/15 hover:!ring-[#8EB4FF]/85'
            }`}
          />
        ))}

        {/* In-page approval feedback overlay */}
        {decision && (
          <button
            type="button"
            onClick={onClearDecision}
            style={{ left: '5%', top: screen.decisionTop ?? '61.5%', width: '90%' }}
            className="absolute flex h-9 touch-manipulation items-center justify-center gap-1.5 whitespace-nowrap rounded-full border border-white/15 bg-[#1B1C1E]/95 px-3 text-[11px] font-semibold text-[#F4F5F6] shadow-lg backdrop-blur-md transition-opacity hover:opacity-90"
          >
            {decision === 'approve' ? (
              <>
                <Check className="h-3.5 w-3.5 shrink-0 text-[#6FD8A6]" />
                <span>{isZh ? '已批准 · 正在运行' : 'Approved · Running'}</span>
              </>
            ) : (
              <>
                <XCircle className="h-3.5 w-3.5 shrink-0 text-[#8B8D93]" />
                <span>{isZh ? '已拒绝 · 已跳过' : 'Denied · Skipped'}</span>
              </>
            )}
          </button>
        )}
      </div>
    </div>
  );
}

function AppleWatchHardwareFrame({
  screen,
  onNavigate,
  showHotspots,
  isZh,
  isDarkTheme,
}: {
  screen: ScreenNode;
  onNavigate: (target: string) => void;
  showHotspots: boolean;
  isZh: boolean;
  isDarkTheme: boolean;
}) {
  const watchShadowClass = isDarkTheme
    ? 'shadow-[0_24px_60px_-12px_rgba(0,0,0,0.85)]'
    : 'shadow-[0_22px_50px_-12px_rgba(12,13,16,0.32)]';

  return (
    <div className="relative flex flex-col items-center py-1">
      <div
        aria-hidden="true"
        className="-mb-2 h-12 w-[106px] rounded-t-[1.35rem] border-x border-t border-white/[0.08] bg-gradient-to-b from-[#0E0F11] via-[#141517] to-[#1B1C1E] shadow-inner md:h-14 md:w-[104px]"
      />
      <div className="relative z-10">
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[5px] top-[23%] h-8 w-[5px] rounded-r-[3px] border-y border-r border-white/20 bg-gradient-to-b from-slate-500 via-slate-700 to-slate-600 shadow"
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[3.5px] top-[52%] h-11 w-[3px] rounded-r-[2px] border-y border-r border-white/15 bg-slate-700/90"
        />
        <InteractiveScreen
          screen={screen}
          preferLightScreen={false}
          isWatch
          onNavigate={onNavigate}
          showHotspots={showHotspots}
          isZh={isZh}
          frameClass={`overflow-hidden rounded-[2.45rem] border border-white/[0.16] bg-[#08090A] p-2.5 ring-1 ring-inset ring-white/[0.05] ${watchShadowClass}`}
          imgClass="aspect-[416/496] w-[206px] rounded-[1.85rem] md:w-[184px] md:rounded-[1.7rem]"
        />
      </div>
      <div
        aria-hidden="true"
        className="-mt-2 h-12 w-[106px] rounded-b-[1.35rem] border-x border-b border-white/[0.08] bg-gradient-to-t from-[#0E0F11] via-[#141517] to-[#1B1C1E] shadow-inner md:h-14 md:w-[104px]"
      />
    </div>
  );
}

export function InteractiveDeviceShowcase() {
  const { locale } = useI18n();
  const { theme } = useTheme();
  const isZh = locale === 'zh-CN';
  const isDarkTheme = theme === 'dark';
  const preferLightScreen = theme === 'light';

  const [platform, setPlatform] = useState<PlatformId>('ios');
  const [mobileSlot, setMobileSlot] = useState<SlotIndex>(1);
  // Tap areas show on hover/focus only; no separate “show tap areas” toggle.
  const showHotspots = false;

  const [slotScreens, setSlotScreens] = useState<Record<PlatformId, [string, string, string]>>({
    ios: ['drawer', 'home', 'chat'],
    android: ['drawer', 'home', 'chat'],
    watch: ['sessions', 'approval', 'chat'],
  });

  const [slotDecisions, setSlotDecisions] = useState<
    Record<
      PlatformId,
      ['approve' | 'deny' | null, 'approve' | 'deny' | null, 'approve' | 'deny' | null]
    >
  >({
    ios: [null, null, null],
    android: [null, null, null],
    watch: [null, null, null],
  });

  // Preload & decode all platforms (dark & light) after initial paint for 0ms switching
  useEffect(() => {
    const priorityTimer = window.setTimeout(() => {
      preloadAndDecode(PRIORITY_PRELOAD_URLS);
    }, 60);

    const idleTimer = window.setTimeout(() => {
      preloadAndDecode(SECONDARY_PRELOAD_URLS);
    }, 500);

    return () => {
      window.clearTimeout(priorityTimer);
      window.clearTimeout(idleTimer);
    };
  }, []);

  const resolveEffectiveScreenKey = (
    targetPlatform: PlatformId,
    slotIdx: SlotIndex,
    rawKey: string,
  ): string => {
    const slotMeta = PLATFORM_SLOTS[targetPlatform][slotIdx];
    // In Glacier White (light) mode, swap default `drawer` (dark-only asset) to `diff` (real light asset)
    if (
      preferLightScreen &&
      slotMeta.lightDefaultScreen &&
      rawKey === slotMeta.defaultScreen
    ) {
      return slotMeta.lightDefaultScreen;
    }
    return rawKey;
  };

  const activeSlots = PLATFORM_SLOTS[platform];
  const activeScreenKeys = slotScreens[platform];
  const activeDecisions = slotDecisions[platform];

  const isModified = activeSlots.some(
    (slot, idx) =>
      activeScreenKeys[idx] !== slot.defaultScreen || activeDecisions[idx] !== null,
  );

  const handleSlotNavigate = (targetPlatform: PlatformId, slotIdx: SlotIndex, target: string) => {
    setSlotScreens((prev) => {
      const nextTuple = [...prev[targetPlatform]] as [string, string, string];
      nextTuple[slotIdx] = target;
      return { ...prev, [targetPlatform]: nextTuple };
    });
    setSlotDecisions((prev) => {
      const nextTuple = [...prev[targetPlatform]] as [
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
      ];
      nextTuple[slotIdx] = null;
      return { ...prev, [targetPlatform]: nextTuple };
    });
  };

  const handleSlotDecision = (
    targetPlatform: PlatformId,
    slotIdx: SlotIndex,
    decision: 'approve' | 'deny' | null,
  ) => {
    setSlotDecisions((prev) => {
      const nextTuple = [...prev[targetPlatform]] as [
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
      ];
      nextTuple[slotIdx] = decision;
      return { ...prev, [targetPlatform]: nextTuple };
    });
  };

  const resetCurrentPlatform = () => {
    setSlotScreens((prev) => ({
      ...prev,
      [platform]: [
        activeSlots[0].defaultScreen,
        activeSlots[1].defaultScreen,
        activeSlots[2].defaultScreen,
      ],
    }));
    setSlotDecisions((prev) => ({
      ...prev,
      [platform]: [null, null, null],
    }));
  };

  const phoneFrameBase =
    'overflow-hidden rounded-[2.25rem] border p-1.5 ring-1 ring-inset ring-white/[0.10]';
  const phoneFrameClass = isDarkTheme
    ? `${phoneFrameBase} border-white/[0.16] bg-gradient-to-b from-[#1B1C1E] via-[#111214] to-[#08090A] shadow-[inset_0_1px_0_rgba(255,255,255,0.16),0_26px_64px_-16px_rgba(0,0,0,0.92)]`
    : `${phoneFrameBase} border-[#0C0D10]/18 bg-[#0C0D10] shadow-[0_22px_48px_-14px_rgba(12,13,16,0.26)]`;
  const centerPhoneFrameClass = isDarkTheme
    ? `${phoneFrameBase} border-white/[0.24] md:border-white/[0.28] bg-gradient-to-b from-[#242527] via-[#131416] to-[#08090A] shadow-[inset_0_1px_0_rgba(255,255,255,0.24),0_30px_76px_-14px_rgba(0,0,0,0.95)]`
    : `${phoneFrameBase} border-[#0C0D10]/20 md:border-[#0C0D10]/32 bg-[#0C0D10] shadow-[0_24px_54px_-14px_rgba(12,13,16,0.32)]`;
  const phoneImgClass =
    'aspect-[1206/2622] w-[276px] rounded-[1.75rem] md:w-[226px] md:rounded-[1.7rem]';

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Platform Switcher Tabs (Unified for Desktop & Mobile, default iOS) */}
      <div className="mb-4 flex justify-center">
        <div
          role="tablist"
          aria-label="Platform"
          className="seg-track inline-flex rounded-full p-1"
        >
          {(
            [
              { id: 'ios', label: 'iOS' },
              { id: 'android', label: 'Android' },
              { id: 'watch', label: 'Apple Watch' },
            ] as const
          ).map((tab) => (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={platform === tab.id}
              onClick={() => setPlatform(tab.id)}
              className={`h-9 touch-manipulation rounded-full px-5 text-[13px] font-semibold transition-colors sm:text-sm ${
                platform === tab.id
                  ? 'seg-thumb text-brand-ink'
                  : 'text-brand-inkSec hover:text-brand-ink'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* Mobile-Only 3-Screen Slot Switcher */}
      <div className="mb-4 flex justify-center md:hidden">
        <div className="seg-track inline-flex rounded-full p-1">
          {activeSlots.map((slot, idx) => {
            const slotIdx = idx as SlotIndex;
            const label = preferLightScreen
              ? isZh
                ? slot.lightTabZh ?? slot.tabZh
                : slot.lightTabEn ?? slot.tabEn
              : isZh
                ? slot.tabZh
                : slot.tabEn;
            return (
              <button
                key={slot.defaultScreen}
                type="button"
                onClick={() => setMobileSlot(slotIdx)}
                className={`h-8 touch-manipulation rounded-full px-3.5 text-xs font-semibold transition-colors ${
                  mobileSlot === slotIdx ? 'seg-thumb text-brand-ink' : 'text-brand-inkSec'
                }`}
              >
                {label}
              </button>
            );
          })}
        </div>
      </div>

      {/* Interactive hint (+ Reset after the visitor has tapped around) */}
      <div className="mb-7 flex min-h-8 flex-wrap items-center justify-center gap-3 text-[13px] text-brand-inkSec">
        <span className="inline-flex items-center gap-1.5">
          <Pointer className="h-3.5 w-3.5 text-brand-inkMuted" />
          <span className="hidden md:inline">
            {isZh ? '三个屏幕都可以点，体验真实 App 流程' : 'Tap inside any screen to try real app flows'}
          </span>
          <span className="md:hidden">
            {isZh ? '点屏幕里的按钮体验真实流程' : 'Tap inside the screen to try real flows'}
          </span>
        </span>
        {isModified && (
          <button
            type="button"
            onClick={resetCurrentPlatform}
            className="glass-btn inline-flex h-8 touch-manipulation items-center gap-1.5 rounded-full px-3.5 text-xs font-semibold"
          >
            <RotateCcw className="h-3 w-3" />
            <span>{isZh ? '重置' : 'Reset'}</span>
          </button>
        )}
      </div>

      {/* Persistent 3-Platform Panels (CSS-toggled for 0ms switches + zero layout shift) */}
      <div className="relative md:min-h-[540px]">
        {isDarkTheme && (
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -inset-x-6 -top-8 bottom-4 -z-10 rounded-[3rem] opacity-90"
            style={{
              background:
                'radial-gradient(ellipse 68% 58% at 50% 42%, rgba(255, 255, 255, 0.065) 0%, rgba(142, 180, 255, 0.04) 42%, transparent 74%)',
            }}
          />
        )}

        {PLATFORMS.map((panelPlatform) => {
          const isCurrent = panelPlatform === platform;
          const panelSlots = PLATFORM_SLOTS[panelPlatform];
          const panelKeys = slotScreens[panelPlatform];
          const panelDecisions = slotDecisions[panelPlatform];
          const panelMap = PLATFORM_SCREENS[panelPlatform];

          return (
            <div
              key={panelPlatform}
              aria-hidden={!isCurrent}
              className={`${
                isCurrent ? 'flex' : 'hidden'
              } flex-col items-center justify-center gap-6 md:min-h-[540px] md:flex-row md:items-center lg:gap-8`}
            >
              {([0, 1, 2] as const).map((slotIdx) => {
                const effectiveKey = resolveEffectiveScreenKey(
                  panelPlatform,
                  slotIdx,
                  panelKeys[slotIdx],
                );
                const screen =
                  panelMap[effectiveKey] ?? panelMap[panelSlots[slotIdx].defaultScreen];
                const decision = effectiveKey === 'chat' ? panelDecisions[slotIdx] : null;
                const isCenter = slotIdx === 1;

                return (
                  <figure
                    key={slotIdx}
                    className={`flex-col items-center justify-between ${
                      mobileSlot === slotIdx ? 'flex' : 'hidden md:flex'
                    }`}
                  >
                    <div className="flex flex-1 items-center justify-center">
                      {panelPlatform === 'watch' ? (
                        <AppleWatchHardwareFrame
                          screen={screen}
                          onNavigate={(target) =>
                            handleSlotNavigate(panelPlatform, slotIdx, target)
                          }
                          showHotspots={showHotspots}
                          isZh={isZh}
                          isDarkTheme={isDarkTheme}
                        />
                      ) : (
                        <InteractiveScreen
                          screen={screen}
                          preferLightScreen={preferLightScreen}
                          onNavigate={(target) =>
                            handleSlotNavigate(panelPlatform, slotIdx, target)
                          }
                          onDecision={(d) => handleSlotDecision(panelPlatform, slotIdx, d)}
                          decision={decision}
                          onClearDecision={() => handleSlotDecision(panelPlatform, slotIdx, null)}
                          showHotspots={showHotspots}
                          isZh={isZh}
                          frameClass={isCenter ? centerPhoneFrameClass : phoneFrameClass}
                          imgClass={phoneImgClass}
                        />
                      )}
                    </div>
                    <figcaption className="mt-3.5 text-xs font-medium text-brand-inkSec">
                      {isZh ? screen.labelZh : screen.labelEn}
                    </figcaption>
                  </figure>
                );
              })}
            </div>
          );
        })}
      </div>
    </section>
  );
}
