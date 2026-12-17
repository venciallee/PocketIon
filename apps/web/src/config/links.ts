const REPO_HOST = 'https://github.com';
const REPO_PATH = ['venciallee', 'PocketIon'].join('/');
const REPO_URL = `${REPO_HOST}/${REPO_PATH}`;

export const SITE_FLAGS = {
  /** iOS app is live on the App Store (non-CN regions). */
  iosReleased: true,
  /** Set to false once iOS, Apple Watch & Android are all live on the stores. */
  appsComingSoon: false,
  /** Set to false once public releases start to reveal the live CHANGELOG.md timeline. */
  changelogComingSoon: false,
};

export const SITE_LINKS = {
  domain: 'https://pocketion.com',
  githubRepo: REPO_URL,
  githubIssues: `${REPO_URL}/issues`,
  githubReleases: `${REPO_URL}/releases`,
  iosDownload: 'https://apps.apple.com/us/app/pocketion/id6844347255',
  androidDownload: `${REPO_URL}/releases`,
};
