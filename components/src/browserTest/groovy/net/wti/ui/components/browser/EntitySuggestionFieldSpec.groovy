package net.wti.ui.components.browser

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Graphics
import com.badlogic.gdx.Input
import com.badlogic.gdx.Input.Keys
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.List.ListStyle
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import net.wti.ui.controls.focus.KeyboardFocusScope
import spock.lang.Specification

class EntitySuggestionFieldSpec extends Specification {
    def previousApp = Gdx.app
    def previousGraphics = Gdx.graphics
    def previousInput = Gdx.input
    Stage stage
    Skin skin
    KeyboardFocusScope scope
    EntitySuggestionField<String> picker
    TextField nextField
    List<String> commits = []

    def setup() {
        Gdx.app = Stub(Application) { getType() >> Application.ApplicationType.HeadlessDesktop }
        Gdx.graphics = Stub(Graphics) { getWidth() >> 800; getHeight() >> 600 }
        Gdx.input = Stub(Input)
        def viewport = new ScreenViewport() {
            @Override void update(int width, int height, boolean center) {
                setWorldSize(width, height)
                setScreenBounds(0, 0, width, height)
            }
            @Override Vector2 unproject(Vector2 point) { point }
        }
        stage = new Stage(viewport, Stub(Batch))
        scope = new KeyboardFocusScope(stage)
        skin = new Skin()
        def data = new BitmapFont.BitmapFontData()
        data.lineHeight = 18
        data.capHeight = 14
        data.spaceXadvance = 8
        (32..126).each { code ->
            def glyph = new BitmapFont.Glyph(id: code, xadvance: 8, width: 8, height: 14)
            data.setGlyph(code, glyph)
        }
        def font = new BitmapFont(data, new TextureRegion(), false) {
            @Override protected void load(BitmapFont.BitmapFontData ignored) {}
        }
        skin.add('default-font', font)
        skin.add('default', new ListStyle(font, Color.YELLOW, Color.WHITE, new BaseDrawable()))
        skin.add('default', new TextField.TextFieldStyle(font, Color.WHITE, new BaseDrawable(), null, new BaseDrawable()))
        picker = new EntitySuggestionField<String>(skin, { it[0] } as EntityBrowserKeyProvider,
                { entry, query -> entry.contains(query) } as EntityBrowserMatcher, 2,
                { it } as java.util.function.Function, { commits << it } as java.util.function.Consumer)
        picker.setEntries(['alpha', 'beta', 'gamma', 'delta'])
        picker.setSelectedKey('a')
        picker.setBounds(10, 100, 300, 150)
        stage.addActor(picker)
        nextField = new TextField('', skin)
        stage.addActor(nextField)
        stage.keyboardFocus = picker.textField
    }

    def cleanup() {
        scope?.dispose()
        stage?.dispose()
        skin?.dispose()
        Gdx.app = previousApp
        Gdx.graphics = previousGraphics
        Gdx.input = previousInput
    }

    void press(int key) {
        stage.keyDown(key)
        stage.keyUp(key)
    }

    def 'filtering and paging only move the highlight until an explicit Enter'() {
        when:
        stage.keyTyped('a' as char)
        3.times { press(Keys.DOWN) }

        then:
        stage.keyboardFocus.is(picker.textField)
        picker.selectedEntity == 'alpha'
        commits.empty
        picker.children[1].children[0].text.toString() == 'gamma'

        when:
        press(Keys.UP)
        stage.keyDown(key)
        stage.keyDown(key)
        stage.keyTyped('\r' as char)
        stage.keyUp(key)

        then:
        commits == ['beta']
        picker.selectedEntity == 'beta'
        picker.textField.text == 'beta'
        stage.keyboardFocus.is(picker.textField)

        where:
        key << [Keys.ENTER, Keys.NUMPAD_ENTER]
    }

    def 'Escape restores the prior key after a filter or an empty result'() {
        when:
        stage.keyTyped(query as char)
        press(Keys.DOWN)
        press(Keys.ESCAPE)
        press(Keys.ENTER)

        then:
        picker.selectedEntity == 'alpha'
        picker.textField.text == 'alpha'
        commits.empty
        stage.keyboardFocus.is(picker.textField)

        where:
        query << ['b', 'z']
    }

    def 'Tab traverses once through the focus scope without taking a suggestion'() {
        when:
        stage.keyTyped('b' as char)
        press(Keys.DOWN)
        stage.keyDown(Keys.TAB)
        stage.keyTyped('\t' as char)
        stage.keyUp(Keys.TAB)

        then:
        stage.keyboardFocus.is(nextField)
        picker.textField.text == 'alpha'
        picker.selectedEntity == 'alpha'
        commits.empty
    }

    def 'a new query or snapshot cannot redirect an armed Enter'() {
        when:
        press(Keys.DOWN)
        stage.keyTyped('g' as char)
        press(Keys.ENTER)

        then:
        commits.empty
        picker.selectedEntity == 'alpha'

        when:
        press(Keys.DOWN)
        picker.setEntries(['amended', 'dog'])
        press(Keys.ENTER)
        press(Keys.ESCAPE)

        then:
        commits.empty
        picker.textField.text == 'amended'

        when:
        picker.setEntries(['dog'])

        then:
        picker.selectedEntity == null
        picker.textField.text.empty
        commits.empty
    }

    def 'only an explicit highlight can commit when typing narrows the matches'() {
        given:
        picker.textField.programmaticChangeEvents = true

        when:
        stage.keyTyped('e' as char)
        press(Keys.DOWN)
        stage.keyTyped('l' as char)
        press(Keys.ENTER)

        then:
        commits.empty
        picker.selectedEntity == 'alpha'

        when:
        press(Keys.DOWN)
        press(Keys.ENTER)
        press(Keys.ENTER)

        then:
        commits == ['delta']
        picker.textField.text == 'delta'
        picker.children[1].children.size == 0
    }

    def 'disabling a highlighted choice requires a fresh selection after unlock'() {
        when:
        stage.keyTyped('b' as char)
        press(Keys.DOWN)
        picker.textField.disabled = true
        picker.textField.disabled = false
        press(Keys.ENTER)

        then:
        commits.empty
        picker.selectedEntity == 'alpha'
        picker.textField.text == 'alpha'
        picker.children[1].children.size == 0

        when:
        stage.keyTyped('b' as char)
        press(Keys.DOWN)
        press(Keys.ENTER)

        then:
        commits == ['beta']
    }

    def 'a pointer held through disable and re-enable cannot commit the old suggestion'() {
        when:
        stage.keyTyped('e' as char)
        picker.validate()
        def row = picker.children[1].children[1] as Label
        def point = row.localToStageCoordinates(new Vector2(4, 4))
        stage.touchDown((int) point.x, (int) point.y, 0, Input.Buttons.LEFT)
        picker.textField.disabled = true
        picker.textField.disabled = false
        stage.touchUp((int) point.x, (int) point.y, 0, Input.Buttons.LEFT)

        then:
        commits.empty
        picker.selectedEntity == 'alpha'
        picker.textField.text == 'alpha'
        picker.children[1].children.size == 0
    }

    def 'tap commits the touched match on release while input keeps focus'() {
        when:
        stage.keyTyped('e' as char)
        picker.validate()
        def row = picker.children[1].children[1] as Label
        def point = row.localToStageCoordinates(new Vector2(4, 4))
        stage.touchDown((int) point.x, (int) point.y, 0, Input.Buttons.LEFT)

        then:
        commits.empty
        stage.keyboardFocus.is(picker.textField)

        when:
        stage.touchUp((int) point.x, (int) point.y, 0, Input.Buttons.LEFT)
        press(Keys.ENTER)

        then:
        commits == ['delta']
        picker.selectedEntity == 'delta'
        stage.keyboardFocus.is(picker.textField)
    }
}
