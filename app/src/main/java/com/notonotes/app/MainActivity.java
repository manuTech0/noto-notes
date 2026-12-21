package com.notonotes.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.NumberPicker;
import android.widget.PopupMenu;
import android.widget.TimePicker;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.Set;

import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.MarkwonSpansFactory;

import org.commonmark.node.Heading;

public final class MainActivity extends Activity {
    private static final String DATE_INSIDE_PAD = " ".repeat(7);
    private static final String DATE_OUTSIDE_GAP = " ".repeat(12);
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private NotesDatabase database;
    private NotesRepository repository;
    private Markwon markwon;
    private Markwon listMarkwon; // Used only by the I/O executor.
    private LinearLayout content;
    private EditText search;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingSearch;
    private static final int IMPORT_ZIP = 201;
    private static final int EXPORT_ZIP = 202;
    private Runnable flush;
    private boolean inHome;
    private boolean archived;
    private boolean trashed;
    private volatile int listRequest;
    private LinearLayout trashActions;
    private Button wipeSelectedButton;
    private final Set<String> selectedTrashIds = new LinkedHashSet<>();
    private LineDocument activeDocument;
    private boolean exactPermissionDialogShowing;
    private boolean inOnboarding;
    private int tutorialStep;
    private boolean animateListIn = true;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppLocale.wrap(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        boolean dark = (getResources().getConfiguration().uiMode & 48) == 32;
        String theme = getPreferences(0).getString("theme", "System");
        if (!theme.equals("System")) dark = theme.equals("Dark") || theme.equals("OLED");
        if (dark) {
            setTheme(android.R.style.Theme_Material_NoActionBar);
            CANVAS = 0xff16150f; PAPER = 0xff242119; TRACK = 0xff38352a;
            INK = 0xfff4efdf; OLIVE = 0xffd3ca98;
        }
        if (theme.equals("OLED")) {
            CANVAS = 0xff000000;
            PAPER = 0xff090909;
            TRACK = 0xff1b1b1b;
            INK = 0xfff5f5f5;
            OLIVE = 0xffd6cf9a;
        }
        super.onCreate(state);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::navigateBack);
        }
        database = new NotesDatabase(this);
        repository = new NotesRepository(database, this);
        io.execute(() -> {
            if (!getPreferences(0).getBoolean("reminders_initialized", false)) {
                repository.rebuildReminders();
                getPreferences(0).edit().putBoolean("reminders_initialized", true).apply();
            } else {
                synchronized (ReminderScheduler.class) {
                    ReminderScheduler.schedule(getApplicationContext(), database.getReadableDatabase());
                }
            }
        });
        markwon = Markwon.create(this);
        if (getPreferences(0).getBoolean("onboarding_complete", false)) showList();
        else showOnboarding();
    }

    private void showList() {
        if (flush != null) flush.run();
        handler.removeCallbacksAndMessages(null);
        flush = null;
        activeDocument = null;
        inHome = true;
        LinearLayout root = screen();
        LinearLayout bar = row();
        ImageButton newNote = iconButton(R.drawable.ic_add, getString(R.string.new_note));
        newNote.setOnClickListener(view -> showEditor(Note.create(getString(R.string.new_note_title), "")));
        root.addView(bar);
        search = new EditText(this);
        search.setHint(R.string.search_notes);
        search.setSingleLine(true);
        search.setBackground(shape(TRACK, 14));
        search.setPadding(dp(16), 0, dp(12), 0);
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        search.setCompoundDrawableTintList(ColorStateList.valueOf(OLIVE));
        search.setCompoundDrawablePadding(dp(8));
        bar.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
        bar.addView(newNote, new LinearLayout.LayoutParams(dp(48), dp(48)));
        ImageButton menuButton = iconButton(R.drawable.ic_menu, getString(R.string.menu));
        menuButton.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, menuButton);
            menu.getMenu().add(getString(R.string.settings)).setOnMenuItemClickListener(item -> {
                showSettings();
                return true;
            });
            menu.show();
        });
        bar.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams folderParams = new LinearLayout.LayoutParams(-1, -2);
        folderParams.topMargin = dp(8);
        root.addView(folderTabs(), folderParams);
        content = column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        LinearLayout listArea = column();
        listArea.setBackground(roundedCorners(CANVAS, 0, 0, 16, 16));
        scroll.setFillViewport(true);
        trashActions = row();
        trashActions.setPadding(dp(12), dp(4), dp(12), dp(4));
        wipeSelectedButton = button(getString(R.string.wipe_selected));
        danger(wipeSelectedButton);
        wipeSelectedButton.setOnClickListener(v -> confirmWipeSelected());
        Button wipeAllButton = button(getString(R.string.wipe_all));
        danger(wipeAllButton);
        wipeAllButton.setOnClickListener(v -> confirmWipeAll());
        trashActions.addView(wipeSelectedButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        trashActions.addView(wipeAllButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        trashActions.setVisibility(trashed ? View.VISIBLE : View.GONE);
        listArea.addView(trashActions, new LinearLayout.LayoutParams(-1, -2));
        updateTrashActions();
        listArea.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(listArea, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            public void onTextChanged(CharSequence s, int st, int before, int count) {
                if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
                String query = s.toString();
                ++listRequest;
                pendingSearch = () -> {
                    pendingSearch = null;
                    if (inHome && !isDestroyed()) loadNotes(query);
                };
                handler.postDelayed(pendingSearch, 250);
            }
            public void afterTextChanged(Editable e) { }
        });
        animateListIn = true;
        loadNotes("");
    }

    private void reloadNotes() {
        if (inHome && !isDestroyed() && search != null) loadNotes(search.getText().toString());
    }

    private void loadNotes(String query) {
        int request = ++listRequest;
        boolean archiveFolder = archived;
        boolean trashFolder = trashed;
        boolean math = getPreferences(0).getBoolean("Math operations", true);
        boolean markdown = getPreferences(0).getBoolean("Markdown system", true);
        io.execute(() -> {
            if (request != listRequest) return;
            List<Note> notes = repository.list(query, archiveFolder, trashFolder);
            if (markdown && listMarkwon == null && !notes.isEmpty()) {
                listMarkwon = Markwon.builder(this).usePlugin(new AbstractMarkwonPlugin() {
                    @Override public void configureSpansFactory(MarkwonSpansFactory.Builder builder) {
                        builder.setFactory(Heading.class, (configuration, props) -> null);
                    }
                }).build();
            }
            NoteBuffer.Formatter formatter = markdown && listMarkwon != null
                    ? listMarkwon::toMarkdown : source -> source;
            List<CharSequence> previews = new java.util.ArrayList<>(notes.size());
            for (Note note : notes) {
                if (request != listRequest) return;
                android.text.SpannableStringBuilder excerpt = new android.text.SpannableStringBuilder();
                for (CharSequence line : NoteBuffer.previewExcerpt(note.body, math, formatter,
                        this::formatNoteError)) {
                    if (excerpt.length() > 0) excerpt.append('\n');
                    excerpt.append(line);
                }
                previews.add(excerpt);
            }
            runOnUiThread(() -> {
                if (request != listRequest || !inHome || isDestroyed()) return;
                boolean animate = animateListIn;
                animateListIn = false;
                content.animate().cancel();
                content.setAlpha(1f);
                content.setTranslationX(0f);
                content.removeAllViews();
                content.setGravity(notes.isEmpty() ? Gravity.CENTER : Gravity.TOP);
                if (notes.isEmpty()) {
                    boolean searching = !query.trim().isEmpty();
                    int empty = archiveFolder ? R.string.archive_empty
                            : trashFolder ? R.string.trash_empty : R.string.notes_empty;
                    TextView message = label(getString(searching ? R.string.search_empty : empty), 21);
                    message.setGravity(Gravity.CENTER);
                    content.addView(message);
                    if (animate) animateRowIn(message, 0);
                    if (!searching && !archived && !trashed) {
                        TextView hint = label(getString(R.string.notes_local_hint), 15);
                        hint.setGravity(Gravity.CENTER);
                        content.addView(hint);
                        if (animate) animateRowIn(hint, 1);
                    }
                }
                for (int i = 0; i < notes.size(); i++) {
                    addNoteRow(notes.get(i), previews.get(i), animate ? i : -1);
                }
            });
        });
    }

    private void addNoteRow(Note note, CharSequence preview, int animateIndex) {
        LinearLayout item = row();
        item.setPadding(dp(16), dp(12), dp(16), dp(12));
        item.setBackground(touch(PAPER, 14));
        LinearLayout text = column();
        text.addView(label(note.title.isEmpty() ? getString(R.string.untitled) : note.title, 18));
        if (preview.length() > 0) {
            TextView description = label("", 14);
            description.setMaxLines(2);
            description.setEllipsize(android.text.TextUtils.TruncateAt.END);
            description.setText(preview);
            text.addView(description);
        }
        item.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView updated = label(DateUtils.getRelativeTimeSpanString(note.updatedAt,
                System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE).toString(), 12);
        updated.setTextColor(0xff777267);
        updated.setGravity(Gravity.END | Gravity.BOTTOM);
        item.addView(updated, new LinearLayout.LayoutParams(-2, -1));
        item.setOnClickListener(v -> showEditor(note));
        item.setFocusable(true);
        if (trashed) {
            CheckBox select = new CheckBox(this);
            select.setButtonTintList(new ColorStateList(new int[][]{
                    {android.R.attr.state_checked}, {}}, new int[]{OLIVE, 0xff777267}));
            select.setChecked(selectedTrashIds.contains(note.id));
            String noteTitle = note.title.isEmpty() ? getString(R.string.note) : note.title;
            select.setContentDescription(getString(R.string.select_note, noteTitle));
            select.setPadding(0, 0, 0, 0);
            select.setOnCheckedChangeListener((button, checked) -> {
                if (checked) selectedTrashIds.add(note.id);
                else selectedTrashIds.remove(note.id);
                updateTrashActions();
            });
            item.addView(select, new LinearLayout.LayoutParams(dp(40), dp(40)));
            Button restore = button(getString(R.string.restore));
            restore.setTextColor(OLIVE);
            restore.setBackground(touch(TRACK, 10));
            restore.setMinWidth(0);
            restore.setMinimumWidth(0);
            restore.setPadding(dp(10), 0, dp(10), 0);
            restore.setOnClickListener(v -> {
                v.setEnabled(false);
                restoreFromTrash(note, item);
            });
            LinearLayout.LayoutParams restoreParams = new LinearLayout.LayoutParams(-2, dp(48));
            restoreParams.leftMargin = dp(8);
            item.addView(restore, restoreParams);
            content.addView(item, spaced());
            if (animateIndex >= 0) animateRowIn(item, animateIndex);
            return;
        }

        FrameLayout card = new FrameLayout(this);
        card.setClipChildren(false);
        boolean restoring = note.archived;
        TextView archiveAction = swipeAction(restoring ? getString(R.string.unarchive) : getString(R.string.archive),
                restoring ? R.drawable.ic_unarchive : R.drawable.ic_archive, OLIVE, CANVAS, Gravity.START);
        TextView trashAction = swipeAction(getString(R.string.move_to_trash), R.drawable.ic_delete,
                DANGER, 0xffffffff, Gravity.END);
        card.addView(archiveAction, new FrameLayout.LayoutParams(-1, -1));
        card.addView(trashAction, new FrameLayout.LayoutParams(-1, -1));
        card.addView(item, new FrameLayout.LayoutParams(-1, -2));
        item.setOnTouchListener(new View.OnTouchListener() {
            float origin;
            float originY;
            boolean dragging;
            final int slop = android.view.ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();

            public boolean onTouch(View v, android.view.MotionEvent event) {
                float offset = event.getRawX() - origin;
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        v.animate().cancel();
                        v.setTranslationX(0f);
                        v.setTranslationY(0f);
                        v.setTranslationZ(0f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        v.setAlpha(1f);
                        archiveAction.setVisibility(View.INVISIBLE);
                        trashAction.setVisibility(View.INVISIBLE);
                        archiveAction.setAlpha(0f);
                        trashAction.setAlpha(0f);
                        origin = event.getRawX();
                        originY = event.getRawY();
                        dragging = false;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        if (dragging || (Math.abs(offset) > slop
                                && Math.abs(offset) > Math.abs(event.getRawY() - originY))) {
                            dragging = true;
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                            float distance = Math.max(-v.getWidth(), Math.min(offset, v.getWidth()));
                            float lift = Math.min(1f, Math.abs(distance) / dp(48));
                            v.setTranslationX(distance);
                            v.setTranslationY(-dp(4) * lift);
                            v.setTranslationZ(dp(8) * lift);
                            v.setScaleX(1f + 0.015f * lift);
                            v.setScaleY(1f + 0.015f * lift);
                            float reveal = Math.min(1f, Math.abs(distance) / dp(56));
                            boolean archiveSide = distance > 0;
                            archiveAction.setVisibility(archiveSide ? View.VISIBLE : View.INVISIBLE);
                            trashAction.setVisibility(archiveSide ? View.INVISIBLE : View.VISIBLE);
                            if (archiveSide) archiveAction.setAlpha(reveal);
                            else trashAction.setAlpha(reveal);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        if (!dragging) {
                            v.performClick();
                            return true;
                        }
                        if (Math.abs(offset) >= Math.max(1, v.getWidth()) * .25f) {
                            if (offset > 0) {
                                animateSwipeOut(v, archiveAction, trashAction, 1f, () -> {
                                    io.execute(() -> repository.archive(note.id, !restoring));
                                    reloadNotes();
                                });
                            } else {
                                settleSwipe(v, archiveAction, trashAction);
                                dialogBuilder()
                                        .setMessage(R.string.move_note_to_trash_title)
                                        .setNegativeButton(R.string.cancel, null)
                                        .setPositiveButton(R.string.move, (dialog, which) ->
                                                animateSwipeOut(v, archiveAction, trashAction, -1f, () -> {
                                                    io.execute(() -> repository.moveToTrash(note.id));
                                                    reloadNotes();
                                                })).show();
                            }
                        } else {
                            settleSwipe(v, archiveAction, trashAction);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        settleSwipe(v, archiveAction, trashAction);
                        return true;
                    default: return false;
                }
            }
        });
        content.addView(card, spaced());
        if (animateIndex >= 0) animateRowIn(card, animateIndex);
    }

    private void restoreFromTrash(Note note, View row) {
        selectedTrashIds.remove(note.id);
        updateTrashActions();
        animateItemOut(row, 1f, () -> {
            io.execute(() -> repository.restore(note.id));
            reloadNotes();
        });
    }

    private void animateRowIn(View view, int index) {
        view.setAlpha(0f);
        view.setTranslationY(dp(12));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(Math.min(index, 4) * 12L)
                .setDuration(130)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    private void animateItemOut(View item, float direction, Runnable endAction) {
        item.animate().cancel();
        if (item.getParent() != null) item.getParent().requestDisallowInterceptTouchEvent(false);
        float target = direction * (Math.max(1, item.getWidth()) + dp(32));
        item.animate()
                .translationX(target)
                .translationY(-dp(4))
                .translationZ(dp(8))
                .alpha(0f)
                .scaleX(0.98f)
                .scaleY(0.98f)
                .setDuration(110)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(endAction)
                .start();
    }

    private void animateSwipeOut(View item, TextView archiveAction, TextView trashAction,
                                 float direction, Runnable endAction) {
        animateItemOut(item, direction, () -> {
            archiveAction.setVisibility(View.INVISIBLE);
            trashAction.setVisibility(View.INVISIBLE);
            endAction.run();
        });
    }

    private void settleSwipe(View item, TextView archiveAction, TextView trashAction) {
        if (item.getParent() != null) item.getParent().requestDisallowInterceptTouchEvent(false);
        item.animate().cancel();
        item.animate()
                .translationX(0f)
                .translationY(0f)
                .translationZ(0f)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(100)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> {
                    archiveAction.setVisibility(View.INVISIBLE);
                    trashAction.setVisibility(View.INVISIBLE);
                    archiveAction.setAlpha(0f);
                    trashAction.setAlpha(0f);
                }).start();
    }

    private TextView swipeAction(String title, int icon, int background, int foreground, int side) {
        TextView action = label(title, 14);
        action.setTextColor(foreground);
        action.setGravity(side | Gravity.CENTER_VERTICAL);
        action.setPadding(dp(16), 0, dp(16), 0);
        action.setBackground(shape(background, 14));
        action.setCompoundDrawablesRelativeWithIntrinsicBounds(
                side == Gravity.START ? icon : 0, 0, side == Gravity.END ? icon : 0, 0);
        action.setCompoundDrawableTintList(ColorStateList.valueOf(foreground));
        action.setCompoundDrawablePadding(dp(8));
        action.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        action.setVisibility(View.INVISIBLE);
        return action;
    }

    private void showEditor(Note original) {
        LinearLayout page = screen();
        LinearLayout bar = row();
        android.graphics.drawable.LayerDrawable headerBackground = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{
                        shape(CANVAS, 0), new android.graphics.drawable.ColorDrawable(TRACK)});
        headerBackground.setLayerHeight(1, dp(1));
        headerBackground.setLayerGravity(1, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        bar.setBackground(headerBackground);
        bar.setElevation(dp(2));
        inHome = false;
        ImageButton back = iconButton(R.drawable.ic_arrow_back, getString(R.string.back));
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back);
        EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setTextSize(20);
        title.setHint(R.string.new_note_title);
        title.setText(original.title);
        bar.addView(title, weight());
        ImageButton save = iconButton(R.drawable.ic_save, getString(R.string.save_changes));
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, -2);
        headerParams.bottomMargin = dp(16);
        page.addView(bar, headerParams);
        LinearLayout lines = column();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        FrameLayout sheet = new FrameLayout(this);
        sheet.addView(lines);
        scroll.addView(sheet);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LineDocument document = new LineDocument(lines, original.body, original.styles);
        activeDocument = document;
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(this);
        strip.setBackgroundColor(TRACK);
        LinearLayout toolbar = row();
        strip.addView(toolbar);
        page.addView(strip);
        boolean[] firstStroke = {true};
        InkPad pad = new InkPad(this, stroke -> {
            if (firstStroke[0]) {
                // A newly opened blank note may only contain a drawing.
                document.changed.run();
                firstStroke[0] = false;
            }
            io.execute(() -> {
                try {
                    repository.addStroke(original.id, stroke);
                } catch (android.database.sqlite.SQLiteException error) {
                    android.util.Log.e("NotoNotes", "Cannot save stroke", error);
                    runOnUiThread(() -> showTransferMessage(getString(R.string.error_save_drawing)));
                }
            });
        });
        sheet.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        io.execute(() -> {
            List<byte[]> stored = repository.strokes(original.id);
            runOnUiThread(() -> {
                if (activeDocument == document && !isDestroyed()) pad.restore(stored);
            });
        });
        installPencil(page, strip, toolbar, document, pad);
        document.addStyleChoice(toolbar, true, getString(R.string.text_size),
                new String[]{getString(R.string.size_small), getString(R.string.size_normal),
                        getString(R.string.size_large), getString(R.string.size_extra_large)},
                new int[]{14, 17, 21, 26});
        document.addStyleChoice(toolbar, false, getString(R.string.text_color),
                new String[]{getString(R.string.color_ink), getString(R.string.color_olive),
                        getString(R.string.color_blue), getString(R.string.color_red)},
                new int[]{INK, OLIVE, 0xff204d90, 0xff902d30});
        addFormatAction(toolbar, document, R.drawable.ic_title, getString(R.string.format_heading), "# ", "");
        addFormatAction(toolbar, document, R.drawable.ic_format_bold, getString(R.string.format_bold), "**", "**");
        addFormatAction(toolbar, document, R.drawable.ic_format_italic, getString(R.string.format_italic), "*", "*");
        addFormatAction(toolbar, document, R.drawable.ic_format_quote, getString(R.string.format_quote), "> ", "");
        addFormatAction(toolbar, document, R.drawable.ic_format_list_bulleted, getString(R.string.format_bullet_list), "- ", "");
        addFormatAction(toolbar, document, R.drawable.ic_format_list_numbered, getString(R.string.format_numbered_list), "1. ", "");
        addFormatAction(toolbar, document, R.drawable.ic_check_box, getString(R.string.format_task_list), "- [ ] ", "");
        addFormatAction(toolbar, document, R.drawable.ic_code, getString(R.string.format_code), "`", "`");
        addFormatAction(toolbar, document, R.drawable.ic_link, getString(R.string.format_link), "[", "](url)");
        addFormatAction(toolbar, document, R.drawable.ic_function, getString(R.string.format_variable),
                getString(R.string.format_variable_prefix), "");
        addFormatAction(toolbar, document, R.drawable.ic_calculate, getString(R.string.format_calculation), "{{ ", " }}");
        addFormatAction(toolbar, document, R.drawable.ic_calendar_month, getString(R.string.format_date),
                "date(" + DATE_INSIDE_PAD,
                ")" + DATE_OUTSIDE_GAP + "= \"" + getString(R.string.description_placeholder) + "\"");
        ImageButton more = iconButton(R.drawable.ic_more_vert, getString(R.string.note_options));
        LinearLayout actions = row();
        actions.setBackground(shape(TRACK, 14));
        save.setBackground(touch(TRACK, 14));
        more.setBackground(touch(TRACK, 14));
        actions.addView(save, new LinearLayout.LayoutParams(dp(48), dp(48)));
        actions.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        bar.addView(actions);
        more.setOnClickListener(v -> {
            PopupMenu options = new PopupMenu(this, more);
            options.getMenu().add(getString(R.string.date_reminders)).setOnMenuItemClickListener(action -> {
                if (flush != null) flush.run();
                showReminderChoices(original.id);
                return true;
            });
            options.getMenu().add(original.archived ? getString(R.string.unarchive) : getString(R.string.archive))
                    .setOnMenuItemClickListener(action -> {
                        if (flush != null) flush.run();
                        io.execute(() -> repository.archive(original.id, !original.archived));
                        showList();
                        return true;
                    });
            options.getMenu().add(getString(R.string.move_to_trash)).setOnMenuItemClickListener(action -> {
                if (flush != null) flush.run();
                io.execute(() -> repository.moveToTrash(original.id));
                showList();
                return true;
            });
            options.show();
        });
        boolean[] dirty = {false};
        boolean[] applyingSavedTitle = {false};
        int[] revision = {0};
        Runnable persist = () -> {
            if (!dirty[0]) return;
            Note snapshot = original.saved(title.getText().toString(), document.source(), document.styles.encode());
            int savedRevision = revision[0];
            dirty[0] = false;
            io.execute(() -> {
                try {
                    String savedTitle = repository.save(snapshot);
                    boolean hasReminder = !DateReminders.parse(snapshot.body).isEmpty();
                    runOnUiThread(() -> {
                        if (activeDocument != document || isDestroyed()) return;
                        if (savedRevision == revision[0] && !title.hasFocus()
                                && !savedTitle.contentEquals(title.getText())) {
                            applyingSavedTitle[0] = true;
                            title.setText(savedTitle);
                            applyingSavedTitle[0] = false;
                        }
                        if (hasReminder && hasWindowFocus()) requestReminderAccess();
                    });
                } catch (android.database.sqlite.SQLiteException error) {
                    android.util.Log.e("NotoNotes", "Cannot save note", error);
                    runOnUiThread(() -> {
                        if (activeDocument == document && savedRevision == revision[0]) dirty[0] = true;
                        showTransferMessage(getString(R.string.error_save_note));
                    });
                }
            });
        };
        flush = persist;
        save.setOnClickListener(v -> {
            handler.removeCallbacks(persist);
            dirty[0] = true;
            persist.run();
        });
        document.changed = () -> {
            if (applyingSavedTitle[0]) return;
            revision[0]++;
            dirty[0] = true;
            handler.removeCallbacks(persist);
            handler.postDelayed(persist, 650);
        };
        title.addTextChangedListener(watch(document.changed));
        setContentView(page);
    }

    private void requestReminderAccess() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !getPreferences(0).getBoolean("reminder_permission_requested", false)) {
            getPreferences(0).edit().putBoolean("reminder_permission_requested", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 101);
        } else {
            offerExactAlarmAccess();
        }
    }

    private void chooseNotesZip(int request) {
        boolean exporting = request == EXPORT_ZIP;
        android.content.Intent picker = new android.content.Intent(exporting
                ? android.content.Intent.ACTION_CREATE_DOCUMENT : android.content.Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        picker.setType("application/zip");
        if (exporting) picker.putExtra(android.content.Intent.EXTRA_TITLE, "noto-notes.zip");
        else picker.putExtra(android.content.Intent.EXTRA_MIME_TYPES,
                new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try {
            startActivityForResult(picker, request);
        } catch (android.content.ActivityNotFoundException error) {
            showTransferMessage(getString(R.string.error_no_file_picker));
        }
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != IMPORT_ZIP && request != EXPORT_ZIP)
                || result != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        io.execute(() -> {
            try {
                int count = request == IMPORT_ZIP ? importNotesZip(uri) : exportNotesZip(uri);
                runOnUiThread(() -> {
                    int message = request == IMPORT_ZIP ? R.plurals.imported_notes : R.plurals.exported_notes;
                    showTransferMessage(getResources().getQuantityString(message, count, count));
                    if (request == IMPORT_ZIP && inHome && !isDestroyed()) loadNotes(search.getText().toString());
                });
            } catch (java.io.IOException | SecurityException | android.database.sqlite.SQLiteException error) {
                android.util.Log.e("NotoNotes", "ZIP transfer failed", error);
                runOnUiThread(() -> showTransferMessage(getString(request == IMPORT_ZIP
                        ? R.string.error_import_zip : R.string.error_export_zip)));
            }
        });
    }

    private int importNotesZip(android.net.Uri uri) throws java.io.IOException {
        java.io.File archive = java.io.File.createTempFile("notes-import-", ".zip", getCacheDir());
        try {
            try (java.io.InputStream input = getContentResolver().openInputStream(uri);
                 java.io.OutputStream output = new java.io.FileOutputStream(archive)) {
                if (input == null) throw new java.io.IOException("Cannot open ZIP");
                NotesZip.copyLimited(input, output, NotesZip.MAX_ARCHIVE_BYTES);
            }
            List<Note> notes = NotesZip.read(archive);
            repository.importNotes(notes);
            return notes.size();
        } finally {
            if (!archive.delete()) android.util.Log.w("NotoNotes", "Could not remove temporary import file");
        }
    }

    private int exportNotesZip(android.net.Uri uri) throws java.io.IOException {
        List<Note> notes = repository.exportableNotes();
        try (java.io.OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) throw new java.io.IOException("Cannot open ZIP destination");
            NotesZip.write(output, notes, getString(R.string.untitled));
        }
        return notes.size();
    }

    private void showTransferMessage(String message) {
        if (!isDestroyed() && !isFinishing()) {
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private int dialogTheme() {
        if (CANVAS == 0xff000000) return R.style.NoteDialogOled;
        return CANVAS == 0xfff7f3ea ? R.style.NoteDialogLight : R.style.NoteDialogDark;
    }

    private android.app.AlertDialog.Builder dialogBuilder() {
        return new android.app.AlertDialog.Builder(this, dialogTheme());
    }

    private String themeLabel(String theme) {
        if ("Light".equals(theme)) return getString(R.string.theme_light);
        if ("Dark".equals(theme)) return getString(R.string.theme_dark);
        if ("OLED".equals(theme)) return getString(R.string.theme_oled);
        return getString(R.string.theme_system);
    }

    private String languageLabel(String code) {
        if (AppLocale.ENGLISH.equals(code)) return getString(R.string.language_english);
        if (AppLocale.INDONESIAN.equals(code)) return getString(R.string.language_indonesian);
        return getString(R.string.language_system);
    }

    private String formatNoteError(IllegalArgumentException error) {
        String message = error instanceof TemplateEngine.TemplateException
                ? formatTemplateError((TemplateEngine.TemplateException) error)
                : error.getMessage();
        return getString(R.string.note_error_suffix, message == null ? "" : message);
    }

    private String formatTemplateError(TemplateEngine.TemplateException error) {
        String message;
        switch (error.code) {
            case UNTERMINATED_EXPRESSION:
                message = getString(R.string.template_error_unterminated_expression);
                break;
            case UNEXPECTED_INPUT:
                message = getString(R.string.template_error_unexpected_input,
                        ((Number) error.args[0]).intValue());
                break;
            case EXPECTED_CLOSING_PARENTHESIS:
                message = getString(R.string.template_error_expected_closing_paren);
                break;
            case EXPECTED_EXPRESSION:
                message = getString(R.string.template_error_expected_expression);
                break;
            case UNTERMINATED_STRING:
                message = getString(R.string.template_error_unterminated_string);
                break;
            case EXPECTED_VARIABLE:
                message = getString(R.string.template_error_expected_variable);
                break;
            case DATE_NO_ARGUMENTS:
                message = getString(R.string.template_error_date_no_args);
                break;
            case UNDEFINED_VARIABLE:
                message = getString(R.string.template_error_undefined_variable, error.args[0]);
                break;
            case INVALID_EXPRESSION:
                message = getString(R.string.template_error_invalid_expression, error.args[0]);
                break;
            case OPERATOR_NEEDS_NUMBERS:
                message = getString(R.string.template_error_operator_needs_numbers);
                break;
            default:
                message = getString(R.string.template_error_division_by_zero);
                break;
        }
        return error.line > 0 ? getString(R.string.template_error_line, error.line, message) : message;
    }

    private void showReminderChoices(String noteId) {
        LineDocument document = activeDocument;
        io.execute(() -> {
            List<ReminderOptions.Option> choices = repository.reminderOptions(noteId);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || document != activeDocument) return;
                android.app.Dialog sheet = new android.app.Dialog(this, dialogTheme());
                sheet.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
                LinearLayout panel = column();
                panel.setPadding(dp(16), dp(12), dp(16), dp(16));
                panel.setBackground(roundedCorners(PAPER, 20, 20, 0, 0));
                LinearLayout header = row();
                header.addView(label(getString(R.string.reminder_types), 22), weight());
                Button close = button(getString(R.string.close));
                close.setOnClickListener(v -> sheet.dismiss());
                header.addView(close);
                panel.addView(header);
                panel.addView(label(getString(R.string.reminder_modes_hint), 14));
                ScrollView scroll = new ScrollView(this) {
                    @Override protected void onMeasure(int width, int height) {
                        int limit = Math.max(dp(64), getWindow().getDecorView().getHeight() * 3 / 4
                                - header.getMeasuredHeight() - dp(80));
                        super.onMeasure(width, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
                    }
                };
                LinearLayout list = column();
                scroll.addView(list);
                panel.addView(scroll);
                if (choices.isEmpty()) list.addView(label(getString(R.string.reminder_empty_hint), 16));
                for (int i = 0; i < choices.size(); i++) {
                    final int position = i;
                    ReminderOptions.Option option = choices.get(i);
                    TextView title = label(option.description.isEmpty()
                            ? getString(R.string.reminder) : option.description, 18);
                    list.addView(title);
                    list.addView(label(option.date.replace('T', ' '), 14));
                    android.widget.Switch enabled = new android.widget.Switch(this);
                    enabled.setText(R.string.enabled);
                    enabled.setChecked(option.enabled);
                    enabled.setMinHeight(dp(48));
                    list.addView(enabled);
                    android.widget.RadioGroup modes = new android.widget.RadioGroup(this);
                    modes.setOrientation(LinearLayout.HORIZONTAL);
                    modes.setBackground(shape(TRACK, 32));
                    modes.setPadding(dp(3), dp(3), dp(3), dp(3));
                    String[] modeLabels = {getString(R.string.notification), getString(R.string.alarm)};
                    String[] modeTags = {"notification", "alarm"};
                    for (int m = 0; m < modeLabels.length; m++) {
                        android.widget.RadioButton mode = new android.widget.RadioButton(this);
                        mode.setId(View.generateViewId());
                        mode.setButtonDrawable(null);
                        mode.setGravity(Gravity.CENTER);
                        mode.setPadding(dp(4), 0, dp(4), 0);
                        android.graphics.drawable.StateListDrawable pill = new android.graphics.drawable.StateListDrawable();
                        int[] checked = {android.R.attr.state_checked};
                        pill.addState(checked, touch(OLIVE, 32));
                        pill.addState(new int[0], touch(TRACK, 32));
                        mode.setBackground(pill);
                        mode.setTextColor(new ColorStateList(new int[][]{checked, new int[0]}, new int[]{PAPER, INK}));
                        mode.setText(modeLabels[m]);
                        mode.setTag(modeTags[m]);
                        modes.addView(mode, new android.widget.RadioGroup.LayoutParams(0, dp(48), 1));
                        if (option.type.equals(modeTags[m])) modes.check(mode.getId());
                    }
                    list.addView(modes);
                    Runnable persist = () -> {
                        String type = (String) modes.findViewById(modes.getCheckedRadioButtonId()).getTag();
                        boolean active = enabled.isChecked();
                        io.execute(() -> repository.setReminderType(noteId, position, type, active));
                    };
                    enabled.setOnCheckedChangeListener((button, checked) -> persist.run());
                    modes.setOnCheckedChangeListener((group, checked) -> persist.run());
                    if (i + 1 < choices.size()) {
                        View divider = new View(this);
                        divider.setBackgroundColor(TRACK);
                        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, dp(1));
                        spacing.setMargins(0, dp(12), 0, dp(8));
                        list.addView(divider, spacing);
                    }
                }
                sheet.setContentView(panel);
                sheet.setCanceledOnTouchOutside(true);
                android.view.Window window = sheet.getWindow();
                window.setBackgroundDrawableResource(android.R.color.transparent);
                window.setGravity(Gravity.BOTTOM);
                window.setLayout(-1, -2);
                sheet.show();
            });
        });
    }

    private TextWatcher watch(Runnable action) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) {}
            public void afterTextChanged(Editable text) { action.run(); }
        };
    }

    private interface BoundaryDeleteHandler {
        boolean deleteBackward();
        boolean deleteForward();
    }

    private static final class LineEditor extends EditText {
        private BoundaryDeleteHandler boundaryHandler;

        LineEditor(Activity context) {
            super(context);
            if (android.os.Build.VERSION.SDK_INT >= 33) setAutoHandwritingEnabled(false);
        }

        void setBoundaryHandler(BoundaryDeleteHandler handler) {
            boundaryHandler = handler;
        }

        private boolean composing() {
            Editable text = getText();
            return text != null
                    && android.view.inputmethod.BaseInputConnection.getComposingSpanStart(text) >= 0;
        }

        @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
            if (boundaryHandler != null && !composing()) {
                if (keyCode == android.view.KeyEvent.KEYCODE_DEL
                        && boundaryHandler.deleteBackward()) return true;
                if (keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL
                        && boundaryHandler.deleteForward()) return true;
            }
            return super.onKeyDown(keyCode, event);
        }

        @Override
        public android.view.inputmethod.InputConnection onCreateInputConnection(
                android.view.inputmethod.EditorInfo outAttrs) {
            android.view.inputmethod.InputConnection base = super.onCreateInputConnection(outAttrs);
            if (base == null) return null;
            return new android.view.inputmethod.InputConnectionWrapper(base, true) {
                @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                    if (!composing() && boundaryHandler != null) {
                        if (beforeLength > 0 && afterLength == 0
                                && boundaryHandler.deleteBackward()) return true;
                        if (beforeLength == 0 && afterLength > 0
                                && boundaryHandler.deleteForward()) return true;
                    }
                    return super.deleteSurroundingText(beforeLength, afterLength);
                }

                @Override public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
                    if (!composing() && boundaryHandler != null) {
                        if (beforeLength > 0 && afterLength == 0
                                && boundaryHandler.deleteBackward()) return true;
                        if (beforeLength == 0 && afterLength > 0
                                && boundaryHandler.deleteForward()) return true;
                    }
                    return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
                }
            };
        }
    }

    private final class LineDocument {
        final LinearLayout layout;
        final LinearLayout rowsHost = column();
        final NoteBuffer buffer;
        final java.util.ArrayList<LineRow> rows = new java.util.ArrayList<>();
        final LineEditor editor;
        final FrameLayout editorFrame = new FrameLayout(MainActivity.this);
        final ImageButton calendarAction = new ImageButton(MainActivity.this);
        final FrameLayout.LayoutParams calendarParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.TOP);
        boolean documentMode;
        boolean syncing;
        int activeIndex = -1;
        int lastIndex;
        Runnable changed = () -> {};

        final TypingStyles styles;
        int typingSize;
        int typingColor;
        int firstStyledLine = -1;
        int lastStyledLine = -1;

        LineDocument(LinearLayout layout, String source, String encodedStyles) {
            styles = new TypingStyles(encodedStyles);
            this.layout = layout;
            boolean math = getPreferences(0).getBoolean("Math operations", true);
            boolean markdown = getPreferences(0).getBoolean("Markdown system", true);
            buffer = new NoteBuffer(source, math, markdown, text -> markwon.toMarkdown(text),
                    MainActivity.this::formatNoteError);
            layout.setClickable(true);
            layout.setOnClickListener(v -> finishEditing());
            layout.addView(rowsHost, new LinearLayout.LayoutParams(-1, -2));

            editor = new LineEditor(MainActivity.this);
            editor.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            editor.setPadding(0, dp(4), dp(48), dp(4));
            editor.setMinHeight(dp(32));
            editor.setGravity(Gravity.TOP | Gravity.START);
            editor.setTypeface(Typeface.DEFAULT);
            applyStyle(editor);
            editor.setSingleLine(false);
            editor.setBoundaryHandler(new BoundaryDeleteHandler() {
                @Override public boolean deleteBackward() { return mergeBackward(); }
                @Override public boolean deleteForward() { return mergeForward(); }
            });
            editor.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                    if (syncing || (!documentMode && activeIndex < 0)) return;
                    if (styles.runs.isEmpty() && typingSize == 0 && typingColor == 0) return;
                    if (documentMode) {
                        String source = text.toString();
                        firstStyledLine = LineText.lineAndColumn(source, start)[0];
                        lastStyledLine = LineText.lineAndColumn(source, start + count)[0];
                    } else {
                        firstStyledLine = activeIndex;
                        lastStyledLine = activeIndex;
                    }
                    int base = editorBase();
                    styles.replace(base + start, before, count, typingSize, typingColor);
                }
                public void afterTextChanged(Editable text) {
                    if (syncing || (!documentMode && activeIndex < 0)) return;
                    paintEditor();
                    onEditorTextChanged();
                }
            });
            editor.setOnFocusChangeListener((v, focused) -> {
                if (!focused) editor.post(() -> {
                    if (!editor.hasFocus()) finishEditing();
                });
            });
            editorFrame.addView(editor, new FrameLayout.LayoutParams(-1, -2));
            calendarAction.setImageResource(R.drawable.ic_calendar_add_on);
            calendarAction.setColorFilter(OLIVE);
            calendarAction.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            calendarAction.setPadding(dp(12), dp(12), dp(12), dp(12));
            calendarAction.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            calendarAction.setContentDescription(getString(R.string.pick_date));
            calendarAction.setTooltipText(getString(R.string.pick_date));
            calendarAction.setVisibility(View.GONE);
            editorFrame.addView(calendarAction, calendarParams);
            calendarAction.setOnClickListener(v -> pickDate());

            for (int i = 0; i < buffer.lineCount(); i++) insertRow(i);
            buffer.renderFrom(0);
            applyRenderedFrom(0);
            updateHints();
        }

        void applyStyle(TextView view) {
            view.setTextSize(17);
            view.setTextColor(INK);
        }

        int editorBase() {
            return documentMode || activeIndex <= 0 ? 0 : documentOffset(activeIndex, 0);
        }

        void paintRun(android.text.Spannable text, int start, int end, TypingStyles.Run run) {
            if (start >= end) return;
            if (run.size() != 0) {
                int pixels = Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                        run.size(), getResources().getDisplayMetrics()));
                text.setSpan(new android.text.style.AbsoluteSizeSpan(pixels), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (run.color() != 0) text.setSpan(new android.text.style.ForegroundColorSpan(run.color()), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        void paintEditor() {
            Editable text = editor.getText();
            for (android.text.style.AbsoluteSizeSpan span : text.getSpans(0, text.length(), android.text.style.AbsoluteSizeSpan.class))
                text.removeSpan(span);
            for (android.text.style.ForegroundColorSpan span : text.getSpans(0, text.length(), android.text.style.ForegroundColorSpan.class))
                text.removeSpan(span);
            if (styles.runs.isEmpty()) return;
            int base = editorBase();
            for (TypingStyles.Run run : styles.runs)
                paintRun(text, Math.max(0, run.start() - base), Math.min(text.length(), run.end() - base), run);
        }

        void addStyleChoice(LinearLayout toolbar, boolean size, String title, String[] labels, int[] values) {
            ImageButton action = iconButton(size ? R.drawable.ic_text_size : R.drawable.ic_text_color, title);
            toolbar.addView(action, new LinearLayout.LayoutParams(dp(48), dp(48)));
            styleChoice(action, false);
            action.setOnClickListener(v -> {
                if (action.isSelected()) {
                    if (size) typingSize = 0;
                    else typingColor = 0;
                    styleChoice(action, false);
                    return;
                }
                android.widget.PopupMenu menu = new android.widget.PopupMenu(MainActivity.this, action);
                for (int i = 0; i < labels.length; i++) {
                    int value = values[i];
                    menu.getMenu().add(labels[i]).setOnMenuItemClickListener(item -> {
                        if (size) typingSize = value;
                        else typingColor = value;
                        styleChoice(action, true);
                        return true;
                    });
                }
                menu.show();
            });
        }

        String source() { return buffer.source(); }

        boolean handleBack() {
            if (!documentMode) return false;
            exitDocumentMode();
            return true;
        }

        final class LineRow {
            final FrameLayout container = new FrameLayout(MainActivity.this);
            final TextView preview = label("", 17);
            float downX;
            float downY;

            LineRow() {
                applyStyle(preview);
                preview.setMinHeight(dp(32));
                preview.setGravity(Gravity.TOP | Gravity.START);
                preview.setTextIsSelectable(false);
                preview.setLongClickable(true);
                preview.setOnTouchListener((v, event) -> {
                    if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                        downX = event.getX();
                        downY = event.getY();
                    }
                    return false;
                });
                preview.setOnClickListener(v -> onPreviewClick(this));
                preview.setOnLongClickListener(v -> onPreviewLongClick(this, v));
                preview.setOnDragListener((v, event) -> onPreviewDrag(this, event));
                container.addView(preview, new FrameLayout.LayoutParams(-1, -2));
            }
        }

        void insertRow(int index) {
            LineRow row = new LineRow();
            rows.add(index, row);
            rowsHost.addView(row.container, index, new LinearLayout.LayoutParams(-1, -2));
        }

        void removeRow(int index) {
            LineRow row = rows.remove(index);
            rowsHost.removeView(row.container);
        }

        void onPreviewClick(LineRow row) {
            if (documentMode) return;
            int index = rows.indexOf(row);
            if (index < 0) return;
            String raw = buffer.line(index);
            if (row.downX <= row.preview.getPaint().measureText("☑  ") && (raw.startsWith("- [ ] ") || raw.startsWith("- [x] ") || raw.startsWith("- [X] "))) {
                buffer.editLine(index, "- [" + (raw.charAt(3) == ' ' ? "x" : " ") + "] " + raw.substring(6));
                buffer.renderFrom(index);
                applyRenderedFrom(index);
                changed.run();
                return;
            }
            int previewOffset = offsetInPreview(row.preview, row.downX, row.downY);
            int cursor = LineText.previewOffsetToRaw(buffer.line(index),
                    buffer.preview(index).toString(), previewOffset);
            editRow(index, cursor);
        }

        boolean onPreviewLongClick(LineRow row, View view) {
            int index = rows.indexOf(row);
            if (index < 0) return false;
            if (row.downX >= 0 && row.downX <= dp(24)) {
                stopLineEditing();
                return view.startDragAndDrop(null, new View.DragShadowBuilder(row.container), row, 0);
            }
            int previewOffset = offsetInPreview(row.preview, row.downX, row.downY);
            int rawOffset = LineText.previewOffsetToRaw(buffer.line(index),
                    buffer.preview(index).toString(), previewOffset);
            int documentOffset = documentOffset(index, rawOffset);
            enterDocumentMode(documentOffset);
            return true;
        }

        boolean onPreviewDrag(LineRow target, android.view.DragEvent event) {
            if (!(event.getLocalState() instanceof LineRow)) return false;
            switch (event.getAction()) {
                case android.view.DragEvent.ACTION_DRAG_ENTERED:
                    target.preview.setBackgroundColor(TRACK);
                    break;
                case android.view.DragEvent.ACTION_DRAG_EXITED:
                case android.view.DragEvent.ACTION_DRAG_ENDED:
                    target.preview.setBackground(null);
                    break;
                case android.view.DragEvent.ACTION_DROP:
                    LineRow source = (LineRow) event.getLocalState();
                    int from = rows.indexOf(source);
                    int to = rows.indexOf(target);
                    if (from >= 0 && to >= 0 && from != to) moveRow(from, to);
                    break;
            }
            return true;
        }

        int offsetInPreview(TextView view, float x, float y) {
            if (view.getLayout() == null) return 0;
            int offset = view.getOffsetForPosition(x, y);
            if (offset < 0) return 0;
            return Math.min(offset, view.getText().length());
        }

        int documentOffset(int line, int column) {
            int offset = column;
            for (int i = 0; i < line; i++) offset += buffer.line(i).length() + 1;
            return offset;
        }

        void applyRenderedFrom(int first) {
            int start = Math.max(0, first);
            for (int i = start; i < rows.size() && i < buffer.lineCount(); i++) {
                if (buffer.changed(i) || (i >= firstStyledLine && i <= lastStyledLine)) {
                    String raw = buffer.line(i);
                    boolean task = raw.startsWith("- [ ] ") || raw.startsWith("- [x] ") || raw.startsWith("- [X] ");
                    TextView preview = rows.get(i).preview;
                    CharSequence shown = task ? (raw.charAt(3) == ' ' ? "☐  " : "☑  ") + raw.substring(6) : buffer.preview(i);
                    if (styles.runs.isEmpty()) preview.setText(shown);
                    else {
                        android.text.SpannableString styled = new android.text.SpannableString(shown);
                        int base = documentOffset(i, 0);
                        int rawPos = task ? 6 : 0;
                        for (int j = task ? 3 : 0; j < styled.length(); j++) {
                            int match = raw.indexOf(styled.charAt(j), rawPos);
                            if (match < 0) continue;
                            int end = j + 1;
                            while (end < styled.length() && match + end - j < raw.length()
                                    && styled.charAt(end) == raw.charAt(match + end - j)) end++;
                            for (TypingStyles.Run run : styles.runs)
                                paintRun(styled, Math.max(j, j + run.start() - base - match),
                                        Math.min(end, j + run.end() - base - match), run);
                            rawPos = match + end - j;
                            j = end - 1;
                        }
                        preview.setText(styled);
                    }
                }
            }
            firstStyledLine = lastStyledLine = -1;
        }

        void updateHints() {
            int count = buffer.lineCount();
            for (int i = 0; i < rows.size(); i++) {
                CharSequence preview = buffer.preview(i);
                boolean empty = preview == null || preview.length() == 0;
                rows.get(i).preview.setHint(empty ? (count == 1 ? getString(R.string.editor_hint) : " ") : null);
            }
        }

        void syncRows(NoteBuffer.Diff diff) {
            int oldEnd = diff.prefix + diff.removed;
            if (diff.inserted > diff.removed) {
                for (int k = 0; k < diff.inserted - diff.removed; k++) insertRow(oldEnd + k);
            } else if (diff.removed > diff.inserted) {
                for (int k = 0; k < diff.removed - diff.inserted; k++) removeRow(diff.prefix + diff.inserted);
            }
        }

        void moveRow(int from, int to) {
            if (!styles.runs.isEmpty()) {
                List<TypingStyles.Run> original = styles.runs;
                styles.runs = new java.util.ArrayList<>();
                int offset = 0;
                for (int i = 0; i < buffer.lineCount(); i++) {
                    int old = i == to ? from : i >= from && i < to ? i + 1 : i > to && i <= from ? i - 1 : i;
                    int start = documentOffset(old, 0);
                    int length = buffer.line(old).length();
                    styles.copySlice(original, start, start + length, offset - start);
                    offset += length + 1;
                }
            }
            int first = buffer.moveLine(from, to);
            LineRow row = rows.remove(from);
            rows.add(to, row);
            rowsHost.removeView(row.container);
            rowsHost.addView(row.container, to, new LinearLayout.LayoutParams(-1, -2));
            buffer.renderFrom(first);
            applyRenderedFrom(first);
            updateHints();
            changed.run();
        }

        void onEditorTextChanged() {
            if (syncing) return;
            String text = editor.getText().toString();
            if (documentMode) {
                NoteBuffer.Diff diff = buffer.syncDocument(text);
                if (diff == null) {
                    if (firstStyledLine >= 0) {
                        applyRenderedFrom(firstStyledLine);
                        changed.run();
                    }
                    return;
                }
                syncRows(diff);
                buffer.renderFrom(diff.prefix);
                applyRenderedFrom(firstStyledLine < 0 ? diff.prefix : Math.min(diff.prefix, firstStyledLine));
                updateHints();
                changed.run();
                return;
            }
            if (activeIndex < 0) return;
            if (text.indexOf('\n') >= 0) {
                onLineMultilineChanged(text);
                return;
            }
            buffer.editLine(activeIndex, text);
            buffer.renderFrom(activeIndex);
            applyRenderedFrom(activeIndex);
            updateHints();
            changed.run();
            positionCalendarAction(editor, calendarAction, calendarParams);
        }

        void onLineMultilineChanged(String text) {
            int selection = editor.getSelectionEnd();
            if (selection < 0) selection = editor.getSelectionStart();
            int caret = Math.max(0, Math.min(selection < 0 ? 0 : selection, text.length()));
            int[] position = LineText.lineAndColumn(text, caret);
            int oldIndex = activeIndex;
            java.util.List<String> parts = LineText.split(text);
            buffer.replaceLineWithText(oldIndex, text);
            for (int k = 1; k < parts.size(); k++) insertRow(oldIndex + k);
            int target = Math.max(0, Math.min(oldIndex + position[0], rows.size() - 1));
            if (target != oldIndex) {
                detachEditorFrame();
                rows.get(oldIndex).preview.setVisibility(View.VISIBLE);
            }
            activeIndex = target;
            lastIndex = target;
            rows.get(target).preview.setVisibility(View.GONE);
            attachEditorFrame(rows.get(target).container);
            buffer.renderFrom(oldIndex);
            applyRenderedFrom(oldIndex);
            setEditorText(buffer.line(target),
                    Math.max(0, Math.min(position[1], buffer.line(target).length())));
            updateHints();
            changed.run();
            editor.requestFocus();
            editor.post(() -> {
                if (!documentMode && activeIndex == target && editor.hasFocus()) showKeyboard();
            });
            positionCalendarAction(editor, calendarAction, calendarParams);
        }

        void editRow(int index, int cursor) {
            if (index < 0 || index >= buffer.lineCount()) return;
            if (documentMode) exitDocumentMode();
            if (activeIndex >= 0 && activeIndex != index && activeIndex < rows.size()) {
                rows.get(activeIndex).preview.setVisibility(View.VISIBLE);
            }
            detachEditorFrame();
            activeIndex = index;
            lastIndex = index;
            rows.get(index).preview.setVisibility(View.GONE);
            attachEditorFrame(rows.get(index).container);
            setEditorText(buffer.line(index), Math.max(0, Math.min(cursor, buffer.line(index).length())));
            positionCalendarAction(editor, calendarAction, calendarParams);
            editor.requestFocus();
            editor.post(() -> {
                if (activeIndex == index && !documentMode && editor.hasFocus()) showKeyboard();
            });
        }

        boolean mergeBackward() {
            if (documentMode || activeIndex <= 0) return false;
            int start = editor.getSelectionStart();
            int end = editor.getSelectionEnd();
            if (start != 0 || end != 0) return false;
            int oldIndex = activeIndex;
            int previousLength = buffer.line(oldIndex - 1).length();
            detachEditorFrame();
            styles.replace(documentOffset(oldIndex, 0) - 1, 1, 0, 0, 0);
            removeRow(oldIndex);
            int newIndex = buffer.mergeWithPrevious(oldIndex);
            activeIndex = newIndex;
            lastIndex = newIndex;
            rows.get(newIndex).preview.setVisibility(View.GONE);
            attachEditorFrame(rows.get(newIndex).container);
            buffer.renderFrom(newIndex);
            applyRenderedFrom(newIndex);
            setEditorText(buffer.line(newIndex), previousLength);
            updateHints();
            changed.run();
            positionCalendarAction(editor, calendarAction, calendarParams);
            editor.requestFocus();
            editor.post(() -> {
                if (!documentMode && activeIndex == newIndex && editor.hasFocus()) showKeyboard();
            });
            return true;
        }

        boolean mergeForward() {
            if (documentMode || activeIndex < 0 || activeIndex >= buffer.lineCount() - 1) return false;
            int length = editor.length();
            int start = editor.getSelectionStart();
            int end = editor.getSelectionEnd();
            if (start != length || end != length) return false;
            int oldLength = buffer.line(activeIndex).length();
            styles.replace(documentOffset(activeIndex, oldLength), 1, 0, 0, 0);
            removeRow(activeIndex + 1);
            int index = buffer.mergeWithNext(activeIndex);
            buffer.renderFrom(index);
            applyRenderedFrom(index);
            setEditorText(buffer.line(index), oldLength);
            updateHints();
            changed.run();
            positionCalendarAction(editor, calendarAction, calendarParams);
            return true;
        }

        void attachEditorFrame(android.view.ViewGroup parent) {
            detachEditorFrame();
            parent.addView(editorFrame, new FrameLayout.LayoutParams(-1, -2));
            editorFrame.setVisibility(View.VISIBLE);
        }

        void detachEditorFrame() {
            if (editorFrame.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) editorFrame.getParent()).removeView(editorFrame);
            }
        }

        void setEditorText(String text, int cursor) {
            syncing = true;
            try {
                editor.setText(text);
                paintEditor();
                int at = Math.max(0, Math.min(cursor, editor.length()));
                editor.setSelection(at);
            } finally {
                syncing = false;
            }
        }

        void enterDocumentMode(int offset) {
            stopLineEditing();
            documentMode = true;
            activeIndex = -1;
            detachEditorFrame();
            rowsHost.setVisibility(View.GONE);
            layout.addView(editorFrame, new LinearLayout.LayoutParams(-1, -2));
            editorFrame.setVisibility(View.VISIBLE);
            String source = buffer.source();
            int at = Math.max(0, Math.min(offset, source.length()));
            int start = at;
            int end = at;
            while (start > 0 && isWordChar(source.charAt(start - 1))) start--;
            while (end < source.length() && isWordChar(source.charAt(end))) end++;
            syncing = true;
            try {
                editor.setText(source);
                paintEditor();
                if (end > start) editor.setSelection(start, end);
                else editor.setSelection(at);
            } finally {
                syncing = false;
            }
            editor.requestFocus();
            editor.post(() -> {
                if (documentMode && editor.hasFocus()) showKeyboard();
            });
        }

        boolean isWordChar(char c) {
            return Character.isLetterOrDigit(c) || c == '_' || c == '\'';
        }

        void exitDocumentMode() {
            if (!documentMode) return;
            documentMode = false;
            detachEditorFrame();
            rowsHost.setVisibility(View.VISIBLE);
            activeIndex = -1;
            calendarAction.setVisibility(View.GONE);
            editor.clearFocus();
            hideKeyboard();
        }

        void stopLineEditing() {
            if (documentMode || activeIndex < 0) return;
            detachEditorFrame();
            if (activeIndex < rows.size()) rows.get(activeIndex).preview.setVisibility(View.VISIBLE);
            activeIndex = -1;
            calendarAction.setVisibility(View.GONE);
        }

        void finishEditing() {
            if (documentMode) {
                exitDocumentMode();
                return;
            }
            if (activeIndex < 0) return;
            stopLineEditing();
            editor.clearFocus();
            hideKeyboard();
        }

        void showKeyboard() {
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.showSoftInput(editor,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }

        void hideKeyboard() {
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        }

        void insert(String prefix, String suffix) {
            if (!documentMode && activeIndex < 0) {
                int at = Math.max(0, Math.min(lastIndex, buffer.lineCount() - 1));
                editRow(at, buffer.line(at).length());
            }
            int rawStart = editor.getSelectionStart();
            int rawEnd = editor.getSelectionEnd();
            int start = Math.max(0, Math.min(rawStart, rawEnd));
            int end = Math.max(0, Math.max(rawStart, rawEnd));
            if (rawStart < 0 || rawEnd < 0) {
                start = editor.length();
                end = start;
            }
            String selected = editor.getText().subSequence(start, end).toString();
            editor.getText().replace(start, end, prefix + selected + suffix);
            if (!documentMode && editor.length() >= 0) {
                int cursor = Math.min(editor.length(), start + prefix.length() + selected.length());
                editor.setSelection(cursor);
            }
        }

        void pickDate() {
            java.util.regex.Matcher match = java.util.regex.Pattern.compile("date\\(([^)]*)\\)\\s*=")
                    .matcher(editor.getText());
            if (!match.find()) return;
            int start = match.start(1);
            int end = match.end(1);
            java.time.LocalDateTime selected = DateText.parse(match.group(1));
            if (selected == null) selected = java.time.LocalDateTime.now().withNano(0);
            final java.time.LocalDateTime initial = selected;

            DatePicker datePicker = new DatePicker(MainActivity.this);
            datePicker.init(initial.getYear(), initial.getMonthValue() - 1,
                    initial.getDayOfMonth(), null);
            TimePicker timePicker = new TimePicker(MainActivity.this);
            timePicker.setIs24HourView(true);
            timePicker.setHour(initial.getHour());
            timePicker.setMinute(initial.getMinute());
            NumberPicker secondsPicker = new NumberPicker(MainActivity.this);
            secondsPicker.setMinValue(0);
            secondsPicker.setMaxValue(59);
            secondsPicker.setValue(initial.getSecond());
            secondsPicker.setWrapSelectorWheel(true);
            secondsPicker.setFormatter(value -> String.format(java.util.Locale.ROOT, "%02d", value));
            secondsPicker.setContentDescription(getString(R.string.seconds));

            LinearLayout pickerContent = column();
            pickerContent.setPadding(dp(20), dp(8), dp(20), dp(8));
            pickerContent.addView(datePicker, new LinearLayout.LayoutParams(-1, -2));
            pickerContent.addView(timePicker, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout secondsRow = row();
            secondsRow.addView(label(getString(R.string.seconds), 16), new LinearLayout.LayoutParams(0, -2, 1));
            secondsRow.addView(secondsPicker, new LinearLayout.LayoutParams(dp(72), dp(120)));
            pickerContent.addView(secondsRow, new LinearLayout.LayoutParams(-1, -2));

            ScrollView scroll = new ScrollView(MainActivity.this);
            scroll.addView(pickerContent);
            android.app.AlertDialog dialog = dialogBuilder()
                    .setTitle(R.string.pick_date_time_title)
                    .setView(scroll)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.ok, (d, which) -> {
                        java.time.LocalDateTime chosen = java.time.LocalDateTime.of(
                                datePicker.getYear(), datePicker.getMonth() + 1,
                                datePicker.getDayOfMonth(), timePicker.getHour(),
                                timePicker.getMinute(), secondsPicker.getValue());
                        String value = DATE_INSIDE_PAD + DateText.format(chosen);
                        editor.getText().replace(start, end, value);
                        editor.setSelection(Math.min(start + value.length(), editor.length()));
                    }).create();
            dialog.show();
        }
    }

    private int CANVAS = 0xfff7f3ea, PAPER = 0xfffdfbf6, TRACK = 0xffefe9dc;
    private int INK = 0xff26221c, OLIVE = 0xff726d50;
    private int DANGER = 0xffb3261e;

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private LinearLayout folderTabs() {
        LinearLayout tabs = row();
        android.widget.RadioGroup folders = new android.widget.RadioGroup(this);
        folders.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {getString(R.string.folder_notes), getString(R.string.folder_archive),
                getString(R.string.folder_trash)};
        for (String name : labels) {
            android.widget.RadioButton tab = new android.widget.RadioButton(this);
            tab.setId(View.generateViewId());
            tab.setButtonDrawable(null);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(2), dp(2), dp(2), dp(2));
            tab.setText(name);
            tab.setTextSize(14);
            tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            int[] checked = {android.R.attr.state_checked};
            tab.setTextColor(new ColorStateList(new int[][]{checked, {}}, new int[]{INK, 0xff777267}));
            android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
            background.addState(checked, connectedTabBackground());
            background.addState(new int[0], roundedCorners(TRACK, 12, 12, 0, 0));
            tab.setBackground(background);
            folders.addView(tab, new android.widget.RadioGroup.LayoutParams(0, dp(52), 1));
        }
        folders.check(folders.getChildAt(archived ? 1 : trashed ? 2 : 0).getId());
        folders.setOnCheckedChangeListener((group, checkedId) -> {
            archived = checkedId == group.getChildAt(1).getId();
            trashed = checkedId == group.getChildAt(2).getId();
            selectedTrashIds.clear();
            updateTrashActions();
            content.removeAllViews();
            animateListIn = true;
            loadNotes(search.getText().toString());
        });
        tabs.addView(folders, new LinearLayout.LayoutParams(-1, -2));
        return tabs;
    }

    private void updateTrashActions() {
        if (trashActions != null) trashActions.setVisibility(trashed ? View.VISIBLE : View.GONE);
        if (wipeSelectedButton != null) wipeSelectedButton.setEnabled(!selectedTrashIds.isEmpty());
    }

    private void confirmWipeSelected() {
        if (selectedTrashIds.isEmpty()) return;
        String[] ids = selectedTrashIds.toArray(new String[0]);
        android.app.AlertDialog dialog = dialogBuilder()
                .setTitle(R.string.wipe_selected_title)
                .setMessage(getResources().getQuantityString(
                        R.plurals.wipe_selected_message, ids.length, ids.length))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.wipe, (dialogInterface, which) -> io.execute(() -> {
                    for (String id : ids) repository.deletePermanently(id);
                    runOnUiThread(() -> {
                        selectedTrashIds.removeAll(java.util.Arrays.asList(ids));
                        updateTrashActions();
                        loadNotes(search.getText().toString());
                    });
                })).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setTextColor(DANGER);
    }

    private void confirmWipeAll() {
        android.app.AlertDialog dialog = dialogBuilder()
                .setTitle(R.string.wipe_all_title)
                .setMessage(R.string.wipe_all_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.wipe_all, (dialogInterface, which) -> io.execute(() -> {
                    repository.deleteAllTrashed();
                    runOnUiThread(() -> {
                        selectedTrashIds.clear();
                        updateTrashActions();
                        loadNotes(search.getText().toString());
                    });
                })).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setTextColor(DANGER);
    }

    private void showSettings() {
        activeDocument = null;
        inHome = false;
        LinearLayout page = screen();
        LinearLayout header = row();
        ImageButton back = iconButton(R.drawable.ic_arrow_back, getString(R.string.back));
        back.setOnClickListener(v -> showList());
        header.addView(back);
        TextView title = label(getString(R.string.settings), 24);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title);
        page.addView(header);
        TextView intro = label(getString(R.string.settings_intro), 14);
        intro.setTextColor(0xff777267);
        intro.setPadding(dp(16), dp(2), dp(16), dp(20));
        page.addView(intro);

        ScrollView scroll = new ScrollView(this);
        LinearLayout settings = column();
        settings.setPadding(dp(16), 0, dp(16), dp(16));
        scroll.addView(settings);

        settings.addView(sectionHeading(getString(R.string.settings_section_appearance)));
        LinearLayout appearance = column();
        appearance.setBackground(shape(PAPER, 16));
        LinearLayout themeRow = row();
        themeRow.setPadding(dp(16), dp(12), dp(16), dp(12));
        themeRow.setMinimumHeight(dp(68));
        themeRow.setBackground(touch(PAPER, 16));
        LinearLayout themeCopy = column();
        themeCopy.addView(label(getString(R.string.theme), 16));
        TextView themeHint = label(getString(R.string.theme_hint), 13);
        themeHint.setTextColor(0xff777267);
        themeCopy.addView(themeHint);
        themeRow.addView(themeCopy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView themeValue = label(getString(R.string.setting_value,
                themeLabel(getPreferences(0).getString("theme", "System"))), 14);
        themeValue.setTextColor(OLIVE);
        themeRow.addView(themeValue);
        String[] themeValues = {"System", "Light", "Dark", "OLED"};
        String[] themeLabels = {getString(R.string.theme_system), getString(R.string.theme_light),
                getString(R.string.theme_dark), getString(R.string.theme_oled)};
        themeRow.setOnClickListener(v -> dialogBuilder()
                .setTitle(R.string.theme).setItems(themeLabels, (dialog, index) -> {
                    getPreferences(0).edit().putString("theme", themeValues[index]).apply();
                    recreate();
                }).show());
        appearance.addView(themeRow);
        View appearanceDivider = new View(this);
        appearanceDivider.setBackgroundColor(TRACK);
        LinearLayout.LayoutParams appearanceDividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        appearanceDividerParams.setMargins(dp(16), 0, dp(16), 0);
        appearance.addView(appearanceDivider, appearanceDividerParams);
        LinearLayout languageRow = row();
        languageRow.setPadding(dp(16), dp(12), dp(16), dp(12));
        languageRow.setMinimumHeight(dp(68));
        languageRow.setBackground(touch(PAPER, 16));
        LinearLayout languageCopy = column();
        languageCopy.addView(label(getString(R.string.language), 16));
        TextView languageHint = label(getString(R.string.language_hint), 13);
        languageHint.setTextColor(0xff777267);
        languageCopy.addView(languageHint);
        languageRow.addView(languageCopy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView languageValue = label(getString(R.string.setting_value,
                languageLabel(AppLocale.get(this))), 14);
        languageValue.setTextColor(OLIVE);
        languageRow.addView(languageValue);
        String[] languageCodes = {AppLocale.SYSTEM, AppLocale.ENGLISH, AppLocale.INDONESIAN};
        String[] languageLabels = {getString(R.string.language_system),
                getString(R.string.language_english), getString(R.string.language_indonesian)};
        languageRow.setOnClickListener(v -> dialogBuilder()
                .setTitle(R.string.language).setItems(languageLabels, (dialog, index) -> {
                    AppLocale.set(this, languageCodes[index]);
                    ReminderScheduler.ensureChannels(this);
                    recreate();
                }).show());
        appearance.addView(languageRow);
        settings.addView(appearance, spaced());

        settings.addView(sectionHeading(getString(R.string.settings_section_reading)));
        LinearLayout rendering = column();
        rendering.setBackground(shape(PAPER, 16));
        addSettingToggle(rendering, getString(R.string.markdown_preview),
                getString(R.string.markdown_preview_hint), "Markdown system");
        View divider = new View(this);
        divider.setBackgroundColor(TRACK);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.setMargins(dp(16), 0, dp(16), 0);
        rendering.addView(divider, dividerParams);
        addSettingToggle(rendering, getString(R.string.calculation_templates),
                getString(R.string.calculation_templates_hint), "Math operations");
        settings.addView(rendering, spaced());
        settings.addView(sectionHeading(getString(R.string.settings_section_backup)));
        LinearLayout backup = column();
        backup.setBackground(shape(PAPER, 16));
        addSettingsAction(backup, getString(R.string.import_zip), getString(R.string.import_zip_hint),
                () -> chooseNotesZip(IMPORT_ZIP));
        addSettingsAction(backup, getString(R.string.export_zip), getString(R.string.export_zip_hint),
                () -> chooseNotesZip(EXPORT_ZIP));
        settings.addView(backup, spaced());

        settings.addView(sectionHeading(getString(R.string.settings_section_alarms)));
        LinearLayout reminderSettings = column();
        reminderSettings.setBackground(shape(PAPER, 16));
        addSettingsAction(reminderSettings, getString(R.string.notifications),
                getString(R.string.notifications_hint), this::openNotificationSettings);
        addSettingsAction(reminderSettings, getString(R.string.notification_sound),
                getString(R.string.notification_sound_hint),
                () -> openReminderChannel(ReminderScheduler.CHANNEL));
        addSettingsAction(reminderSettings, getString(R.string.alarm_sound),
                getString(R.string.alarm_sound_hint),
                () -> openReminderChannel(ReminderScheduler.ALARM_CHANNEL));
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            addSettingsAction(reminderSettings, getString(R.string.precise_reminders),
                    getString(R.string.precise_reminders_hint), this::openExactAlarmSettings);
        }
        settings.addView(reminderSettings, spaced());
        settings.addView(sectionHeading(getString(R.string.settings_section_help)));
        LinearLayout help = column();
        help.setBackground(shape(PAPER, 16));
        addSettingsAction(help, getString(R.string.tutorial_permissions),
                getString(R.string.tutorial_permissions_hint), this::showOnboarding);
        settings.addView(help, spaced());
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    private void addSettingsAction(LinearLayout parent, String title, String description, Runnable action) {
        LinearLayout item = column();
        item.setPadding(dp(16), dp(12), dp(16), dp(12));
        item.setBackground(touch(PAPER, 12));
        item.addView(label(getString(R.string.setting_value, title), 16));
        TextView hint = label(description, 13);
        hint.setTextColor(0xff777267);
        item.addView(hint);
        item.setOnClickListener(v -> action.run());
        parent.addView(item);
    }

    private void openNotificationSettings() {
        android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
        startActivity(intent);
    }

    private void openReminderChannel(String channel) {
        ReminderScheduler.ensureChannels(this);
        android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel);
        startActivity(intent);
    }

    private void showOnboarding() {
        inOnboarding = true;
        inHome = false;
        activeDocument = null;
        LinearLayout page = screen();
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = column();
        content.setPadding(dp(24), dp(16), dp(24), dp(24));
        scroll.addView(content);
        android.widget.ImageView illustration = new android.widget.ImageView(this);
        illustration.setImageResource(R.drawable.onboarding_reminders);
        illustration.setContentDescription(getString(R.string.onboarding_illustration));
        illustration.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        content.addView(illustration, new LinearLayout.LayoutParams(-1, dp(180)));
        TextView title = label(getString(R.string.onboarding_title), 24);
        content.addView(title);
        content.addView(label(getString(R.string.onboarding_subtitle), 15));
        if (tutorialStep == 0) {
        content.addView(sectionHeading(getString(R.string.onboarding_step1_title)));
        content.addView(label(getString(R.string.onboarding_step1_body), 15));
        } else if (tutorialStep == 1) {
        content.addView(sectionHeading(getString(R.string.onboarding_step2_title)));
        content.addView(label(getString(R.string.onboarding_step2_body), 15));
        } else {
        content.addView(sectionHeading(getString(R.string.onboarding_step3_title)));
        content.addView(label(getString(R.string.onboarding_step3_body), 15));
        Button notifications = button(getString(R.string.notification_settings));
        notifications.setOnClickListener(v -> openNotificationSettings());
        content.addView(notifications, spaced());
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            Button precise = button(getString(R.string.precise_alarm_settings));
            precise.setOnClickListener(v -> openExactAlarmSettings());
            content.addView(precise, spaced());
        }
        content.addView(label(getString(R.string.onboarding_restore_note), 14));
        }
        if (tutorialStep > 0) {
            Button back = button(getString(R.string.previous));
            back.setOnClickListener(v -> { tutorialStep--; showOnboarding(); });
            content.addView(back, spaced());
        }
        Button done = button(getString(tutorialStep == 2 ? R.string.get_started : R.string.next));
        done.setOnClickListener(v -> {
            if (tutorialStep == 2) finishOnboarding();
            else { tutorialStep++; showOnboarding(); }
        });
        content.addView(done, spaced());
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    private void finishOnboarding() {
        tutorialStep = 0;
        inOnboarding = false;
        getPreferences(0).edit().putBoolean("onboarding_complete", true).apply();
        showList();
    }

    private TextView sectionHeading(String text) {
        TextView heading = label(text, 15);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPadding(dp(4), dp(14), dp(4), dp(8));
        return heading;
    }

    private void addSettingToggle(LinearLayout group, String title, String description, String key) {
        LinearLayout setting = row();
        setting.setPadding(dp(16), dp(10), dp(12), dp(10));
        setting.setMinimumHeight(dp(72));
        LinearLayout copy = column();
        copy.addView(label(title, 16));
        TextView detail = label(description, 13);
        detail.setTextColor(0xff777267);
        copy.addView(detail);
        setting.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setShowText(false);
        toggle.setContentDescription(title);
        toggle.setChecked(getPreferences(0).getBoolean(key, true));
        toggle.setOnCheckedChangeListener((button, checked) ->
                getPreferences(0).edit().putBoolean(key, checked).apply());
        setting.addView(toggle);
        setting.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));
        group.addView(setting);
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation") // API 29–32 callback.
    @Override public void onBackPressed() { navigateBack(); }

    private void navigateBack() {
        if (inOnboarding) { finishOnboarding(); return; }
        if (activeDocument != null && activeDocument.handleBack()) return;
        if (!inHome || archived || trashed) {
            archived = false;
            trashed = false;
            showList();
        } else finish();
    }

    private void offerExactAlarmAccess() {
        if (android.os.Build.VERSION.SDK_INT < 31 || exactPermissionDialogShowing
                || isFinishing() || isDestroyed()
                || getPreferences(0).getBoolean("exact_alarm_prompted", false)) return;
        android.app.AlarmManager alarms = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
        if (alarms.canScheduleExactAlarms()) return;
        exactPermissionDialogShowing = true;
        getPreferences(0).edit().putBoolean("exact_alarm_prompted", true).apply();
        dialogBuilder()
                .setTitle(R.string.precise_reminders)
                .setMessage(R.string.precise_alarm_prompt_message)
                .setNegativeButton(R.string.not_now, null)
                .setPositiveButton(R.string.open_settings, (dialog, which) -> openExactAlarmSettings())
                .setOnDismissListener(dialog -> exactPermissionDialogShowing = false)
                .show();
    }

    private void openExactAlarmSettings() {
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                android.net.Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException unavailable) {
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101 && !inOnboarding) handler.post(this::offerExactAlarmAccess);
    }

    @Override protected void onResume() {
        super.onResume();
        if (database != null) io.execute(() -> {
            synchronized (ReminderScheduler.class) {
                ReminderScheduler.schedule(getApplicationContext(), database.getReadableDatabase());
            }
        });
    }

    @Override protected void onPause() {
        if (flush != null) flush.run();
        super.onPause();
    }

    private LinearLayout screen() {
        LinearLayout layout = column();
        layout.setBackgroundColor(CANVAS);
        layout.setPadding(dp(16), dp(12), dp(16), dp(16));
        layout.setFitsSystemWindows(true);
        layout.setFocusableInTouchMode(true);
        return layout;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private GradientDrawable roundedCorners(int color, int topLeft, int topRight,
                                             int bottomRight, int bottomLeft) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadii(new float[]{dp(topLeft), dp(topLeft), dp(topRight), dp(topRight),
                dp(bottomRight), dp(bottomRight), dp(bottomLeft), dp(bottomLeft)});
        return drawable;
    }

    private android.graphics.drawable.Drawable connectedTabBackground() {
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                roundedCorners(CANVAS, 12, 12, 0, 0), new ConnectedTabBorder()});
    }

    private final class ConnectedTabBorder extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        ConnectedTabBorder() {
            paint.setColor(TRACK);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            float half = paint.getStrokeWidth() / 2f;
            float left = bounds.left + half;
            float right = bounds.right - half;
            float top = bounds.top + half;
            float bottom = bounds.bottom;
            float radius = dp(12);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(left, bottom);
            path.lineTo(left, top + radius);
            path.quadTo(left, top, left + radius, top);
            path.lineTo(right - radius, top);
            path.quadTo(right, top, right, top + radius);
            path.lineTo(right, bottom);
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private RippleDrawable touch(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x30726d50), shape(fill, radius), shape(PAPER, radius));
    }

    private void positionCalendarAction(EditText editor, ImageButton button,
                                        FrameLayout.LayoutParams params) {
        java.util.regex.Matcher match = java.util.regex.Pattern.compile("date\\(([^)]*)\\)\\s*=")
                .matcher(editor.getText());
        if (!match.find()) {
            button.setVisibility(View.GONE);
            editor.setMinHeight(dp(32));
            return;
        }
        button.setVisibility(View.VISIBLE);
        editor.setMinHeight(dp(48));
        params.gravity = Gravity.END | Gravity.TOP;
        button.setLayoutParams(params);
    }

    private TextView label(String text, int size) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(INK);
        if (size >= 18) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(0, dp(4), 0, dp(4));
        return label;
    }

    private ImageButton iconButton(int icon, String description) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setColorFilter(INK);
        button.setBackground(touch(CANVAS, 12));
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setTooltipText(description);
        return button;
    }

    private void installPencil(LinearLayout page, View strip, LinearLayout toolbar, LineDocument document, InkPad pad) {
        ImageButton pencil = iconButton(R.drawable.ic_pencil, getString(R.string.drawing));
        toolbar.addView(pencil, new LinearLayout.LayoutParams(dp(48), dp(48)));
        styleChoice(pencil, false);
        ImageButton eraser = iconButton(R.drawable.ic_eraser, getString(R.string.eraser));
        toolbar.addView(eraser, new LinearLayout.LayoutParams(dp(48), dp(48)));
        styleChoice(eraser, false);
        LinearLayout panel = row();
        panel.setBackgroundColor(android.graphics.Color.TRANSPARENT);

        panel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(48));
        placement.bottomMargin = dp(12);
        page.addView(panel, page.indexOfChild(strip), placement);
        int[] colors = {INK, OLIVE, 0xff347cc2, 0xffcb4747};
        String[] names = {getString(R.string.color_ink), getString(R.string.color_olive),
                getString(R.string.color_blue), getString(R.string.color_red)};
        int[] icons = {R.drawable.ic_brush_thin, R.drawable.ic_brush_medium, R.drawable.ic_brush_thick};
        String[] thickness = {getString(R.string.brush_thin), getString(R.string.brush_medium),
                getString(R.string.brush_thick)};
        int selectedWidth = getPreferences(0).getInt("penWidth", 0);
        int selectedColor = getPreferences(0).getInt("penColor", 0);
        pad.width = 1 + 2 * selectedWidth;
        pad.color = colors[selectedColor];
        for (int i = 0; i < icons.length + colors.length; i++) {
            boolean brush = i < icons.length;
            int index = brush ? i : i - icons.length;
            ImageButton option = iconButton(brush ? icons[index] : R.drawable.ic_color_dot,
                    brush ? thickness[index] : names[index]);
            option.setPadding(0, 0, 0, 0);
            if (!brush) option.setColorFilter(colors[index]);
            panel.addView(option, new LinearLayout.LayoutParams(0, -1, 1));
            paletteChoice(option, index == (brush ? selectedWidth : selectedColor));
            option.setOnClickListener(v -> {
                if (brush && pad.erasing) pad.eraserWidth = 8 << index;
                else if (brush) pad.width = 1 + 2 * index;
                else pad.color = colors[index];
                getPreferences(0).edit().putInt(brush ? (pad.erasing ? "eraserWidth" : "penWidth") : "penColor", index).apply();
                for (int j = brush ? 0 : icons.length; j < (brush ? icons.length : panel.getChildCount()); j++)
                    paletteChoice(panel.getChildAt(j), panel.getChildAt(j) == option);
            });
        }
        panel.setVisibility(View.GONE);
        View.OnClickListener toggle = v -> {
            boolean erase = v == eraser;
            pad.drawing = !pad.drawing || pad.erasing != erase;
            pad.erasing = erase;
            int width = getPreferences(0).getInt(erase ? "eraserWidth" : "penWidth", erase ? 1 : 0);
            if (erase) pad.eraserWidth = 8 << width;
            for (int i = 0; i < panel.getChildCount(); i++) {
                View option = panel.getChildAt(i);
                if (i < icons.length) paletteChoice(option, i == width);
                else option.setVisibility(erase ? View.GONE : View.VISIBLE);
            }
            if (pad.drawing) {
                document.finishEditing();
                page.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(page.getWindowToken(), 0);
            }
            panel.setVisibility(pad.drawing ? View.VISIBLE : View.GONE);
            styleChoice(pencil, pad.drawing && !erase);
            styleChoice(eraser, pad.drawing && erase);
        };
        pencil.setOnClickListener(toggle);
        eraser.setOnClickListener(toggle);
    }

    private void paletteChoice(View option, boolean selected) {
        option.setSelected(selected);
        option.setBackground(touch(selected ? (OLIVE & 0x00ffffff) | 0x44000000 : 0, 8));
    }

    private void styleChoice(ImageButton option, boolean selected) {
        option.setSelected(selected);
        option.setColorFilter(selected ? PAPER : INK);
        option.setBackground(touch(selected ? OLIVE : TRACK, 8));
    }

    private void addFormatAction(LinearLayout toolbar, LineDocument document, int icon,
                                 String description, String prefix, String suffix) {
        ImageButton action = iconButton(icon, description);
        action.setBackground(touch(TRACK, 8));
        action.setOnClickListener(v -> document.insert(prefix, suffix));
        toolbar.addView(action, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setTextColor(INK);
        button.setStateListAnimator(null);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(touch(CANVAS, 12));
        return button;
    }

    private void danger(Button button) {
        button.setTextColor(0xffffffff);
        button.setBackground(touch(DANGER, 12));
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(8), 0, dp(8));
        return params;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        io.execute(database::close);
        io.shutdown();
        super.onDestroy();
    }
}
