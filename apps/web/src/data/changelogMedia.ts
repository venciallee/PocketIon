import iosApprovalImg from '@repo/docs/ue/ios/v2-ios-chat.png';

export interface ReleaseScreenshot {
  src: string;
  alt: string;
  caption: string;
}

/**
 * Optional visual attachments per release version (matched against `## vX.Y.Z`
 * headings in root `CHANGELOG.md`). Add screenshots here whenever a release
 * introduces new UI or interactive features.
 */
export const CHANGELOG_MEDIA: Record<string, ReleaseScreenshot[]> = {
  'v0.0.1': [
    { src: iosApprovalImg, alt: 'iOS Cascade Chat', caption: 'iOS' },
  ],
};
