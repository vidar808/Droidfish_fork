package org.petero.droidfish;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Rect;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.ViewCompat;

import org.petero.droidfish.gamelogic.DroidChessController;
import org.petero.droidfish.gamelogic.DroidChessController.EditTarget;
import org.petero.droidfish.gamelogic.Game.CommentInfo;
import org.petero.droidfish.gamelogic.Game.GameState;
import org.petero.droidfish.gamelogic.GameTree.Node;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** All entry points edit the board selection, independent of the move being browsed. */
final class GameEditDialog {
    private final Context context;
    private final DroidChessController ctrl;
    private final EditTarget target;
    private final boolean start;
    private final String move;

    GameEditDialog(Context context, DroidChessController ctrl) {
        this.context = context;
        this.ctrl = ctrl;
        target = ctrl.editTarget();
        start = target.node.getParent() == null;
        move = target.branch.isEmpty() ? target.move :
                context.getString(R.string.edit_branch, target.move, target.branch);
    }

    private void setTitle(View title, int heading) {
        TextView header = title.findViewById(R.id.edit_heading);
        header.setText(heading);
        ViewCompat.setAccessibilityHeading(header, true);
        TextView selected = title.findViewById(R.id.edit_target);
        if (heading == R.string.edit_game) {
            title.findViewById(R.id.edit_shortcut).setVisibility(View.VISIBLE);
            // Keep actions reachable in deeply nested games. The form and confirmation scroll.
            selected.setMaxLines(3);
            selected.setEllipsize(TextUtils.TruncateAt.END);
        }
        selected.setText(start ? context.getString(R.string.edit_start) :
                context.getString(R.string.edit_selected_move, move));
    }

    Dialog menu(Runnable onHeadersSaved) {
        Map<Integer, Runnable> actions = new LinkedHashMap<>();
        if (ctrl.humansTurn())
            actions.put(R.string.edit_comments, this::comments);
        actions.put(R.string.edit_headers, () -> headers(onHeadersSaved));
        actions.put(R.string.add_eco, ctrl::addECO);
        if (ctrl.canMoveVariationUp())
            actions.put(R.string.move_var_up, () -> ctrl.moveVariation(-1));
        if (ctrl.canMoveVariationDown())
            actions.put(R.string.move_var_down, () -> ctrl.moveVariation(1));
        GameMode mode = ctrl.getGameMode();
        if ((mode.analysisMode() || (mode.playerWhite() && mode.playerBlack() && !mode.clocksActive()))
                && !ctrl.inCheck())
            actions.put(R.string.add_null_move, ctrl::makeHumanNullMove);
        if (!start || target.node.getFirstChild() != null)
            actions.put(start ? R.string.delete_all_moves : R.string.delete_line, this::confirmDelete);

        String[] labels = new String[actions.size()];
        int i = 0;
        for (int label : actions.keySet())
            labels[i++] = context.getString(label);
        Runnable[] commands = actions.values().toArray(new Runnable[0]);
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View title = View.inflate(builder.getContext(), R.layout.game_edit_title, null);
        setTitle(title, R.string.edit_game);
        return builder.setCustomTitle(title).setItems(labels, (dialog, which) -> {
            if (ctrl.isCurrent(target))
                commands[which].run();
            else
                positionChanged();
        }).create();
    }

    private void positionChanged() {
        DroidFishApp.toast(R.string.edit_changed, Toast.LENGTH_LONG);
    }

    private void confirmDelete() {
        new AlertDialog.Builder(context)
                .setTitle(start ? R.string.delete_all_moves : R.string.delete_line)
                .setMessage(start ? context.getString(R.string.delete_all_question) :
                        context.getString(R.string.delete_line_question, move))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    if (ctrl.isCurrent(target))
                        ctrl.removeSubTree();
                    else
                        positionChanged();
                }).show();
    }

    private void headers(Runnable onSaved) {
        Map<String, String> original = new LinkedHashMap<>();
        GameState state = ctrl.getHeaders(original);
        if (state == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View form = View.inflate(builder.getContext(), R.layout.edit_headers, null);
        ViewCompat.setAccessibilityHeading(form.findViewById(R.id.header_heading), true);

        Map<String, EditText> fields = new LinkedHashMap<>();
        fields.put("Event", form.findViewById(R.id.ed_header_event));
        fields.put("Site", form.findViewById(R.id.ed_header_site));
        fields.put("Date", form.findViewById(R.id.ed_header_date));
        fields.put("Round", form.findViewById(R.id.ed_header_round));
        fields.put("White", form.findViewById(R.id.ed_header_white));
        fields.put("Black", form.findViewById(R.id.ed_header_black));
        for (Map.Entry<String, EditText> field : fields.entrySet())
            field.getValue().setText(original.get(field.getKey()));

        String[] scores = {"*", "1-0", "1/2-1/2", "0-1"};
        String[] choices = {context.getString(R.string.header_unfinished),
                context.getString(R.string.header_white_wins), context.getString(R.string.header_draw),
                context.getString(R.string.header_black_wins)};
        int selected = Arrays.asList(scores).indexOf(state.pgnResult);
        Spinner result = form.findViewById(R.id.ed_game_result);
        if (state.resultFixed) {
            result.setVisibility(View.GONE);
            form.findViewById(R.id.header_result_label).setVisibility(View.GONE);
            View fixed = form.findViewById(R.id.header_fixed);
            String reason = context.getString(fixedReason(state));
            ((TextView) form.findViewById(R.id.header_score)).setText(choices[selected]);
            ((TextView) form.findViewById(R.id.header_reason)).setText(reason);
            fixed.setContentDescription(choices[selected] + ". " + reason);
            fixed.setVisibility(View.VISIBLE);
        } else {
            ArrayAdapter<String> adapter = new ArrayAdapter<>(builder.getContext(),
                    android.R.layout.simple_spinner_item, choices);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            result.setAdapter(adapter);
            result.setSelection(selected);
        }

        AlertDialog dialog = builder.setView(form).create();
        form.findViewById(R.id.header_cancel).setOnClickListener(button -> dialog.cancel());
        form.findViewById(R.id.header_save).setOnClickListener(button -> {
            if (!ctrl.isCurrent(target) || state != ctrl.getHeaders(new LinkedHashMap<>())) {
                positionChanged();
            } else {
                // Sending the entire header map can duplicate time controls and rewrite
                // tags that the editor never displayed.
                Map<String, String> changes = new LinkedHashMap<>();
                for (Map.Entry<String, EditText> field : fields.entrySet()) {
                    String value = field.getValue().getText().toString();
                    String previous = original.get(field.getKey());
                    if (previous == null) previous = "";
                    if (!value.equals(previous) && !value.trim().equals(previous))
                        changes.put(field.getKey(), value.trim());
                }
                int choice = result.getSelectedItemPosition();
                if (!state.resultFixed && choice >= 0 && choice != selected)
                    changes.put("Result", scores[choice]);
                if (!changes.isEmpty()) {
                    ctrl.setHeaders(changes);
                    onSaved.run();
                }
            }
            dialog.dismiss();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    private static int fixedReason(GameState state) {
        switch (state) {
        case WHITE_MATE:
        case BLACK_MATE:
            return R.string.header_checkmate;
        case WHITE_STALEMATE:
        case BLACK_STALEMATE:
            return R.string.header_stalemate;
        case DRAW_NO_MATE:
            return R.string.header_material;
        default:
            throw new IllegalArgumentException("Editable result: " + state);
        }
    }

    private void comments() {
        CommentInfo draft = ctrl.getComments();
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View content = View.inflate(builder.getContext(), R.layout.edit_comments, null);
        setTitle(content, R.string.edit_comments);
        EditText before = content.findViewById(R.id.ed_comments_pre);
        EditText annotation = content.findViewById(R.id.ed_comments_nag);
        EditText after = content.findViewById(R.id.ed_comments_post);
        View error = content.findViewById(R.id.annotation_error);
        if (start) {
            content.findViewById(R.id.move_comment_fields).setVisibility(View.GONE);
            ((TextView) content.findViewById(R.id.post_comment_label)).setText(R.string.comment_game);
        } else {
            before.setText(draft.preComment);
            String glyph = Node.nagStr(draft.nag).trim();
            annotation.setText(glyph.isEmpty() && draft.nag > 0 ? Integer.toString(draft.nag) : glyph);
        }
        after.setText(draft.postComment);
        annotation.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                error.setVisibility(View.GONE);
            }
        });

        AlertDialog dialog = builder.setView(content).create();
        content.findViewById(R.id.comment_cancel).setOnClickListener(button -> dialog.cancel());
        content.findViewById(R.id.comment_save).setOnClickListener(button -> {
            if (!start) {
                int nag = Node.strToNag(annotation.getText().toString());
                if (nag < 0) {
                    annotation.requestFocus();
                    error.setVisibility(View.VISIBLE);
                    error.post(() -> annotation.requestRectangleOnScreen(
                            new Rect(0, 0, annotation.getWidth(), annotation.getHeight() + error.getHeight()), true));
                    return;
                }
                draft.nag = nag;
                draft.preComment = before.getText().toString().trim();
            }
            draft.postComment = after.getText().toString().trim();
            if (!ctrl.setComments(draft))
                positionChanged();
            dialog.dismiss();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }
}
