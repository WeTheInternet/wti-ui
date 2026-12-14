package net.wti.ui.form.impl

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Graphics
import com.badlogic.gdx.Input
import com.badlogic.gdx.Input.Keys
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import net.wti.ui.controls.focus.KeyboardFocusScope
import net.wti.ui.gdx.theme.GdxTheme
import spock.lang.Specification

import static net.wti.ui.form.impl.WtiFormFieldTemporal.State.*

class WtiFormFieldTemporalSpec extends Specification {
    def oldApp = Gdx.app, oldInput = Gdx.input, oldGraphics = Gdx.graphics
    Skin skin = new Skin()
    GdxTheme theme
    Stage stage
    KeyboardFocusScope scope

    def setup() {
        Gdx.app = Stub(Application) { getType() >> Application.ApplicationType.HeadlessDesktop }
        Gdx.input = Stub(Input)
        Gdx.graphics = Stub(Graphics) { getWidth() >> 800; getHeight() >> 600 }
        def viewport = new ScreenViewport() {
            @Override void update(int width, int height, boolean center) {
                setWorldSize(width, height)
                setScreenBounds(0, 0, width, height)
            }
        }
        stage = new Stage(viewport, Stub(Batch))
        scope = new KeyboardFocusScope(stage)
        def data = new BitmapFont.BitmapFontData(lineHeight: 18, capHeight: 14, spaceXadvance: 8)
        (32..126).each { code ->
            data.setGlyph(code, new BitmapFont.Glyph(id: code, xadvance: 8, width: 8, height: 14))
        }
        def font = new BitmapFont(data, new TextureRegion(), false) {
            @Override protected void load(BitmapFont.BitmapFontData ignored) {}
        }
        skin.add('default-font', font)
        skin.add('default', new Label.LabelStyle(font, Color.WHITE))
        skin.add('default', new TextButton.TextButtonStyle(new BaseDrawable(), null, null, font))
        skin.add('default', new TextField.TextFieldStyle(font, Color.WHITE, new BaseDrawable(), null, new BaseDrawable()))
        theme = Stub(GdxTheme) { getSkin() >> skin }
    }

    def cleanup() {
        scope?.dispose()
        stage?.dispose()
        skin.dispose()
        Gdx.app = oldApp
        Gdx.input = oldInput
        Gdx.graphics = oldGraphics
    }

    def "date #draft in #pattern is #expected without changing the model during editing"() {
        given:
        def writes = []
        def field = WtiFormFieldTemporal.date(theme, pattern, { null }, { writes << it })

        when:
        field.editor.text = draft

        then:
        field.state == expected
        writes.empty
        field.commit() == (expected == VALID)
        writes == (result ? [result] : [])

        where:
        pattern      | draft        | expected   | result
        'yyyy-MM-dd' | ''           | EMPTY      | null
        'yyyy-MM-dd' | '2024-02-'   | INCOMPLETE | null
        'yyyy-MM-dd' | '2024/02/29' | INVALID    | null
        'yyyy-MM-dd' | '2024-02-29' | VALID      | new FormDate(2024, 2, 29)
        'yyyy-MM-dd' | '1900-02-29' | INVALID    | null
        'dd.MM.yyyy' | '29.02.2000' | VALID      | new FormDate(2000, 2, 29)
        'MM/dd/yyyy' | '04/31/2026' | INVALID    | null
        'MM/dd/yyyy' | '12/01/2026' | VALID      | new FormDate(2026, 12, 1)
        'yyyy-MM-dd' | '0000-01-01' | INVALID    | null
    }

    def "time #draft is #expected and repeated Apply delivers at most one typed value"() {
        given:
        def writes = []
        def field = WtiFormFieldTemporal.time(theme, { null }, { writes << it })

        when:
        field.editor.text = draft

        then:
        field.state == expected
        writes.empty
        field.commit() == (expected == VALID)
        field.commit() == (expected == VALID)
        writes == (result == null ? [] : [result])

        where:
        draft    | expected   | result
        '00:00'  | VALID      | 0
        '12:00'  | VALID      | 720
        '23:59'  | VALID      | 1439
        '24:00'  | INVALID    | null
        '23:60'  | INVALID    | null
        '12:0'   | INCOMPLETE | null
        '12:000' | INVALID    | null
        'a'      | INVALID    | null
    }

    def "Stage preserves a draft across range errors and Tab, submits once and restores on Escape"() {
        given:
        def writes = [600]
        def field = WtiFormFieldTemporal.time(theme, { writes.last() }, { writes << it })
        field.addValidator { it >= 720 ? null : 'Afternoon only' }
        stage.addActor(field)
        field.pack()
        stage.keyboardFocus = field.editor

        when:
        field.editor.selectAll()
        '11:45'.each { stage.keyTyped(it as char) }
        key(Keys.ENTER)

        then:
        field.state == INVALID
        field.errorMessage.text.toString() == 'Afternoon only'
        field.editor.text == '11:45'
        writes == [600]

        when:
        field.editor.selectAll()
        '12:45'.each { stage.keyTyped(it as char) }
        key(Keys.TAB)

        then:
        field.state == VALID
        field.errorMessage.text.toString().empty
        stage.keyboardFocus instanceof TextButton
        writes == [600]

        when:
        key(Keys.ENTER)
        key(Keys.TAB)
        stage.keyDown(Keys.ENTER)
        stage.keyTyped('\r' as char)
        stage.keyUp(Keys.ENTER)

        then:
        stage.keyboardFocus.is(field.editor)
        writes == [600, 765]

        when:
        field.editor.text = '99:61'
        key(Keys.ESCAPE)

        then:
        field.editor.text == '12:45'
        field.state == VALID
        writes == [600, 765]
    }

    def "cancel reloads a changed source in the caller's date order without submitting"() {
        given:
        def source = new FormDate(2026, 12, 1)
        def writes = []
        def field = WtiFormFieldTemporal.date(theme, 'dd/MM/yyyy', { source }, { writes << it })
        assert field.editor.text == '01/12/2026'

        when:
        field.editor.text = '03/04/'
        source = new FormDate(2028, 2, 29)
        field.cancel()

        then:
        field.editor.text == '29/02/2028'
        writes.empty
    }

    private void key(int code) {
        stage.keyDown(code)
        stage.keyUp(code)
    }
}
