package net.wti.ui.modelbind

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
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import net.wti.ui.controls.focus.KeyboardFocusScope
import spock.lang.Specification
import xapi.fu.Do
import xapi.model.X_Model
import xapi.model.api.ModelList

class ModelListTextEditorSpec extends Specification {
    def oldApp = Gdx.app, oldInput = Gdx.input, oldGraphics = Gdx.graphics
    Skin skin = new Skin()
    Stage stage
    KeyboardFocusScope scope
    ModelListBinding<BindingItem, ModelListTextEditor<BindingItem>> parents
    def lists = [:]
    def submissions = []
    def released = []
    String nextId = 'new'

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
        parents = new ModelListBinding({ it.key.id }, { id ->
            def field = new ModelListTextEditor(skin, { it.title }, { item(nextId, '') }, { changes ->
                if (changes.values().any { it.empty }) {
                    return 'Enter a title'
                }
                submissions << [id, changes]
                lists[id] = items(*changes.collect { k, v -> item(k, v) })
                parents.refresh()
                null
            })
            field.name = id
            field
        }, { field, parent -> field.setList(lists[parent.key.id]) }, { field ->
            released << field.name
            field.dispose()
        })
        stage.addActor(parents.view)
    }

    def cleanup() {
        parents?.dispose()
        scope?.dispose()
        stage?.dispose()
        skin.dispose()
        Gdx.app = oldApp
        Gdx.input = oldInput
        Gdx.graphics = oldGraphics
    }

    def 'same child IDs stay scoped to their parent across child and parent moves'() {
        given:
        lists.one = items(item('a', 'First'), item('b', 'Second'))
        lists.two = items(item('a', 'Other'))
        parents.setList(items(item('one'), item('two')))
        def one = parents.view.findActor('one')
        def two = parents.view.findActor('two')
        def input = edit(one, 'b')
        stage.keyboardFocus = input
        input.selectAll()

        when:
        stage.keyTyped('x' as char)
        key(Keys.UP)
        key(Keys.UP)
        parents.setList(items(item('two'), item('one')))
        stage.keyTyped('y' as char)
        stage.act(0f)

        then:
        ids(one) == ['b', 'a']
        stage.keyboardFocus.is(input)
        edit(one, 'b').text == 'xy'
        edit(two, 'a').text == 'Other'
        lists.one.collect { it.title } == ['First', 'Second']
        submissions.empty
        released.empty

        when:
        activate(one, 'Apply')
        parents.refresh()
        activate(one, 'Apply')

        then:
        submissions.size() == 1
        submissions.first()[0] == 'one'
        submissions.first()[1].keySet().toList() == ['b', 'a']
        lists.one.collect { it.title } == ['xy', 'First']

        when:
        submissions.first()[1].clear()

        then:
        thrown(UnsupportedOperationException)
    }

    def 'add, rejected Apply, correction and removal remain local through Cancel'() {
        given:
        lists.one = items(item('a', 'Original'))
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')

        when:
        activate(one, 'Add')

        then:
        stage.keyboardFocus.is(edit(one, 'new'))
        !one.apply()
        one.children[1].text.toString() == 'Enter a title'
        ids(one) == ['a', 'new']
        submissions.empty

        when:
        stage.keyTyped('z' as char)
        key(Keys.UP)
        activate(one.findActor('a'), 'Remove')

        then:
        ids(one) == ['new']
        stage.keyboardFocus.is(edit(one, 'new'))
        edit(one, 'new').text == 'z'
        lists.one.collect { it.title } == ['Original']

        when:
        key(Keys.ESCAPE)

        then:
        ids(one) == ['a']
        edit(one, 'a').text == 'Original'
        submissions.empty

        when:
        activate(one.findActor('a'), 'Remove')

        then:
        stage.keyboardFocus.text.toString() == 'Add'
        ids(one).empty
        one.apply()
        submissions == [['one', [:]]]
    }

    def 'an outside change blocks stale Apply until explicit reload'() {
        given:
        lists.one = items(item('a', 'Original'), item('b', 'Next'))
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')
        def input = edit(one, 'a')
        stage.keyboardFocus = input

        when:
        key(Keys.DOWN)
        lists.one = items(item('a', 'Updated'), item('b', 'Next'))
        parents.refresh()

        then:
        !one.apply()
        ids(one) == ['b', 'a']
        input.text == 'Original'
        submissions.empty

        when:
        activate(one, 'Cancel')

        then:
        ids(one) == ['a', 'b']
        edit(one, 'a').text == 'Updated'
    }

    def 'add and reorder submit once without losing text outside the skin or editing the source'() {
        given:
        def original = items(item('a', 'Café'), item('b', 'Tea'))
        lists.one = original
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')

        when:
        activate(one, 'Add')
        stage.keyTyped('q' as char)
        activate(one.findActor('new'), 'Up')
        activate(one.findActor('b'), 'Remove')
        activate(one, 'Apply')

        then:
        submissions == [['one', [a: 'Café', 'new': 'q']]]
        original.collect { it.title } == ['Café', 'Tea']

        when:
        parents.refresh()
        activate(one, 'Cancel')

        then:
        ids(one) == ['a', 'new']
        edit(one, 'new').text == 'q'
    }

    def 'duplicate Add cannot replace an existing or pending removed row'() {
        given:
        nextId = 'a'
        lists.one = items(item('a', 'Original'))
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')

        when:
        activate(one, 'Add')

        then:
        edit(one, 'a').text == 'Original'
        ids(one) == ['a']

        when:
        activate(one.findActor('a'), 'Remove')
        activate(one, 'Add')

        then:
        ids(one).empty
        submissions.empty
    }

    def 'a synchronous replacement on Apply detaches the old member without moving focus'() {
        given:
        def detach = Mock(Do)
        lists.one = items(observed(detach))
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')
        def input = edit(one, 'a')
        stage.keyboardFocus = input

        when:
        input.text = 'Updated'
        def accepted = one.apply()

        then:
        accepted
        1 * detach.done()
        stage.keyboardFocus.is(input)
        edit(one, 'a').text == 'Updated'
        submissions == [['one', [a: 'Updated']]]
    }

    def 'a multiline replacement cannot truncate the draft or change its source'() {
        given:
        lists.one = items(item('a', 'Original'))
        parents.setList(items(item('one')))
        def one = parents.view.findActor('one')

        when:
        one.setList(items(item('a', 'First\nSecond')))

        then:
        thrown(IllegalArgumentException)
        edit(one, 'a').text == 'Original'
        submissions.empty
    }

    def 'parent removal and disposal detach each nested listener once and drop child focus'() {
        given:
        def detachOne = Mock(Do)
        def detachTwo = Mock(Do)
        lists.one = items(observed(detachOne))
        lists.two = items(observed(detachTwo))
        def first = item('one')
        def models = items(first, item('two'))
        parents.setList(models)
        def one = parents.view.findActor('one')
        stage.keyboardFocus = edit(one, 'a')

        when:
        models.remove(first)
        stage.act(0f)

        then:
        1 * detachOne.done()
        0 * detachTwo.done()
        stage.keyboardFocus == null
        released == ['one']
        !one.apply()

        when:
        parents.dispose()
        parents.dispose()

        then:
        1 * detachTwo.done()
        0 * detachOne.done()
        released == ['one', 'two']
    }

    private BindingItem observed(Do detach) {
        Stub(BindingItem) {
            getKey() >> X_Model.newKey('test', 'bindingItem', 'a')
            getTitle() >> 'Observed'
            onGlobalChange(_) >> detach
        }
    }

    private static BindingItem item(String id, String title = '') {
        def value = X_Model.create(BindingItem)
        value.key = X_Model.newKey('test', 'bindingItem', id)
        value.title = title
        value
    }

    private static ModelList<BindingItem> items(BindingItem... values) {
        def list = X_Model.create(ModelList)
        list.setModelType(BindingItem)
        values.each { list.add(it) }
        list
    }

    private static List ids(Table field) { field.children[0].children*.name }
    private static TextField edit(Table field, String id) { field.findActor(id).children[0] }

    private void activate(Table table, String caption) {
        def actions = table instanceof ModelListTextEditor ? table.children[2] : table
        stage.keyboardFocus = actions.children.find { it instanceof TextButton && it.text.toString() == caption }
        assert stage.keyboardFocus != null
        key(Keys.ENTER)
    }

    private void key(int code) {
        stage.keyDown(code)
        stage.keyUp(code)
    }
}
