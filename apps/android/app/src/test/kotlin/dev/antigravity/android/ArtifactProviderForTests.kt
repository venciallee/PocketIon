package dev.antigravity.android

import android.app.Application
import android.content.pm.ProviderInfo
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.components.ArtifactPreviewFileProvider

/**
 * A phone attaches the provider when the app starts. Robolectric does it at the first use, and until then the provider
 * still has the folder of the test before in its static cache.
 */
internal fun attachArtifactPreviewProvider() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    ArtifactPreviewFileProvider().attachInfo(
        app,
        ProviderInfo().apply {
            authority = ArtifactPreviewFileProvider.authority(app)
            grantUriPermissions = true
        },
    )
}
