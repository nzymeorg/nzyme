import React, {useEffect, useMemo, useRef} from "react";
import {EditorState, Prec, RangeSetBuilder, StateEffect} from "@codemirror/state";
import {Decoration, EditorView, keymap, placeholder, ViewPlugin} from "@codemirror/view";
import {defaultKeymap, history, historyKeymap, insertNewlineKeepIndent, isolateHistory} from "@codemirror/commands";
import {
  acceptCompletion,
  autocompletion,
  closeCompletion,
  completionKeymap,
  completionStatus,
  moveCompletionSelection,
  selectedCompletionIndex,
  setSelectedCompletion,
  startCompletion
} from "@codemirror/autocomplete";
import {forceLinting, linter} from "@codemirror/lint";
import filterExpressions from "./FilterExpression";

// Marks a transaction after which text that did not change has to be looked at again.
const refreshed = StateEffect.define();

const isRefresh = (update) => update.transactions.some((tr) => tr.effects.some((e) => e.is(refreshed)));

const textOf = (state) => state.doc.toString();

/*
 * onStatus gets null or {kind: "error"|"hint"|"pending", text}. With applyOnBlur, text that reads as filters is also
 * applied when the input is left: inside of a form, nobody expects that what is written has to be confirmed first.
 * onValidity is told with every change if the text reads as filters, so that such a form can refuse to be saved.
 */
export default function FilterExpressionInput({fields, dynamicOptions, filters, onApply, onStatus, applyOnBlur,
                                               onValidity}) {

  const host = useRef(null);
  const view = useRef(null);
  const applied = useRef("");
  const written = useRef("");
  const forced = useRef(false);
  const onApplyRef = useRef(onApply);
  const onStatusRef = useRef(onStatus);
  const applyOnBlurRef = useRef(applyOnBlur);
  const onValidityRef = useRef(onValidity);

  const setStatus = (status) => onStatusRef.current(status);

  const language = useMemo(() => filterExpressions(fields, dynamicOptions), [fields, dynamicOptions]);
  const languageRef = useRef(language);
  const filtersText = useMemo(() => language.write(filters), [language, filters]);

  onApplyRef.current = onApply;
  onStatusRef.current = onStatus;
  applyOnBlurRef.current = applyOnBlur;
  onValidityRef.current = onValidity;
  languageRef.current = language;

  // While the caret is at the end of the text, an unfinished filter is not an error yet.
  const assess = (editor) => {
    const text = textOf(editor.state);
    const caret = editor.state.selection.main.head;
    const read = languageRef.current.read(text);
    const typing = editor.hasFocus && !forced.current && caret >= text.trimEnd().length;
    const suggestions = typing ? languageRef.current.suggestionsAt(text, caret) : null;

    const muted = !typing ? [] : read.errors.filter((e) => {
      return e.tail || (suggestions.options.length > 0 && e.to > suggestions.from && e.from <= caret);
    });

    return {read: read, caret: caret, muted: muted, visible: read.errors.filter((e) => !muted.includes(e))};
  }

  const statusOf = (editor) => {
    const {read, caret, muted, visible} = assess(editor);

    if (visible.length > 0) {
      const atCaret = visible.find((e) => caret >= e.from && caret <= e.to) || visible[0];
      return {kind: "error", text: atCaret.message};
    }

    const expected = muted.find((e) => e.tail);
    if (expected) {
      return {kind: "hint", text: expected.message};
    }

    if (read.tree && languageRef.current.write(read.tree) !== applied.current) {
      return {kind: "pending", text: "Press Enter to apply. Shift+Enter starts a new line."};
    }

    return null;
  }

  useEffect(() => {
    const apply = (editor) => {
      const read = languageRef.current.read(textOf(editor.state));
      if (!read.tree) {
        forced.current = true;
        editor.dispatch({effects: refreshed.of(null)});
        forceLinting(editor);
        return;
      }

      // What was applied may be written anew in the standard form.
      written.current = textOf(editor.state);
      onApplyRef.current(read.tree);
    }

    const completions = (context) => {
      const suggestions = languageRef.current.suggestionsAt(textOf(context.state), context.pos);
      if (suggestions.options.length === 0) {
        return null;
      }

      return {
        from: suggestions.from,
        to: suggestions.to,
        filter: false,
        options: suggestions.options.map((option) => ({
          label: option.label,
          detail: option.detail || undefined,
          apply: (editor, completion, from, to) => {
            const spaced = /^[ \t]/.test(editor.state.sliceDoc(to, to + 1));
            const insert = completion.label + (spaced ? "" : " ");
            editor.dispatch({
              changes: {from: from, to: to, insert: insert},
              selection: {anchor: from + insert.length + (spaced ? 1 : 0)},
              userEvent: "input.complete"
            });
            startCompletion(editor);
          }
        }))
      };
    }

    const highlighting = ViewPlugin.fromClass(class {
      constructor(editor) {
        this.decorations = this.marks(editor);
      }

      update(update) {
        if (update.docChanged || isRefresh(update)) {
          this.decorations = this.marks(update.view);
        }
      }

      marks(editor) {
        const builder = new RangeSetBuilder();
        languageRef.current.scan(textOf(editor.state)).tokens.forEach((token) => {
          if (token.to > token.from) {
            builder.add(token.from, token.to, Decoration.mark({class: "filter-expression-" + token.kind}));
          }
        });
        return builder.finish();
      }
    }, {decorations: (plugin) => plugin.decorations});

    const enter = (editor) => {
      if (completionStatus(editor.state) === "active") {
        if (selectedCompletionIndex(editor.state) !== null) {
          return acceptCompletion(editor);
        }
        closeCompletion(editor);
      }

      apply(editor);
      return true;
    }

    const tab = (editor) => {
      if (completionStatus(editor.state) !== "active") {
        return false;
      }

      if (selectedCompletionIndex(editor.state) === null) {
        moveCompletionSelection(true)(editor);
      }
      return acceptCompletion(editor);
    }

    const editor = new EditorView({
      parent: host.current,
      state: EditorState.create({
        doc: "",
        extensions: [
          history(),
          EditorView.lineWrapping,
          EditorView.contentAttributes.of({"aria-label": "Filter expression", spellcheck: "false", autocapitalize: "off"}),
          placeholder("Type a field name"),
          Prec.highest(keymap.of([
            {key: "Enter", run: enter},
            {key: "Mod-Enter", run: enter},
            {key: "Shift-Enter", run: insertNewlineKeepIndent},
            {key: "Tab", run: tab}
          ])),
          autocompletion({
            override: [completions], defaultKeymap: false, selectOnOpen: false, interactionDelay: 0, icons: false,
            aboveCursor: false
          }),
          keymap.of([...completionKeymap.filter((b) => b.key !== "Enter"), ...defaultKeymap, ...historyKeymap]),
          highlighting,
          linter((linted) => assess(linted).visible.map((e) => ({
            from: e.from, to: Math.max(e.to, e.from), severity: "error", message: e.message
          })), {delay: 200, needsRefresh: (update) => update.selectionSet || update.focusChanged || isRefresh(update)}),
          EditorView.updateListener.of((update) => {
            if (update.docChanged) {
              forced.current = false;
            }

            if (update.docChanged || update.selectionSet || update.focusChanged || isRefresh(update)) {
              setStatus(statusOf(update.view));
            }

            if (onValidityRef.current && (update.docChanged || isRefresh(update))) {
              onValidityRef.current(languageRef.current.read(textOf(update.state)).tree !== null);
            }

            // What was typed so far picks the first suggestion. With nothing typed, Enter applies the filters.
            if (completionStatus(update.state) === "active" && selectedCompletionIndex(update.state) === null) {
              const head = update.state.selection.main.head;
              if (languageRef.current.suggestionsAt(textOf(update.state), head).partial !== "") {
                Promise.resolve().then(() => {
                  if (view.current && completionStatus(view.current.state) === "active"
                      && selectedCompletionIndex(view.current.state) === null) {
                    view.current.dispatch({effects: setSelectedCompletion(0)});
                  }
                });
              }
            }
          }),
          EditorView.domEventHandlers({
            blur: (event, left) => {
              const read = languageRef.current.read(textOf(left.state));
              if (applyOnBlurRef.current && read.tree && languageRef.current.write(read.tree) !== applied.current) {
                written.current = textOf(left.state);
                onApplyRef.current(read.tree);
              }
            },
            focus: (event, focused) => {
              if (focused.state.doc.length === 0) {
                window.setTimeout(() => { if (view.current === focused && focused.hasFocus) startCompletion(focused); }, 0);
              }
            }
          })
        ]
      })
    });

    view.current = editor;

    return () => {
      view.current = null;
      editor.destroy();
      onStatusRef.current(null);
      if (onValidityRef.current) {
        onValidityRef.current(true);
      }
    };
  }, []);

  /*
   * The filters changed outside of the text, or the options that values are written with arrived. The text follows,
   * unless somebody is typing: text that was not applied yet is never replaced.
   */
  useEffect(() => {
    const editor = view.current;
    if (!editor) {
      return;
    }

    // Compared the way the text reads, so that "active" and "ACTIVE" of a list are the same filter.
    const reread = language.read(filtersText);
    applied.current = reread.tree ? language.write(reread.tree) : filtersText;
    forced.current = false;

    const effects = [refreshed.of(null)];
    if (textOf(editor.state) === written.current && filtersText !== written.current) {
      written.current = filtersText;
      editor.dispatch({
        changes: {from: 0, to: editor.state.doc.length, insert: filtersText},
        selection: {anchor: filtersText.length},
        annotations: isolateHistory.of("full"),
        effects: effects
      });
    } else {
      editor.dispatch({effects: effects});
    }
    forceLinting(editor);
  }, [filtersText, language]);

  return <div className="filter-expression form-control" ref={host} />;
}
