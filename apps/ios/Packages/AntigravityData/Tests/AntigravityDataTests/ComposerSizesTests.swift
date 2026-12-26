import AntigravityData
import Testing

/// The composer's sizes hang together (`v2-ds-composer-model`). One of them changed alone would move the row.
@Suite("Composer sizes")
struct ComposerSizesTests {
    @Test("One line is as high as the button and its distances")
    func height() {
        #expect(PocketIonSpec.Composer.height == PocketIonSpec.Composer.button + 2 * PocketIonSpec.Composer.inset)
    }

    @Test("The corner follows the button")
    func corner() {
        #expect(PocketIonSpec.Composer.corner == PocketIonSpec.Composer.button / 2 + PocketIonSpec.Composer.inset)
    }

    @Test("The circle fills the room of the button")
    func circle() {
        #expect(PocketIonSpec.Composer.circle == PocketIonSpec.Composer.button)
    }
}
