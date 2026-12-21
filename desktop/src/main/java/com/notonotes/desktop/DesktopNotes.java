package com.notonotes.desktop;

import com.notonotes.app.TemplateEngine;
import com.notonotes.app.NotesZip;
import com.notonotes.app.Note;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

public final class DesktopNotes {
    private final JFrame frame = new JFrame("Noto Notes");
    private final Path directory = Path.of(System.getProperty("user.home"), ".noto-notes", "notes");
    private final Preferences settings = Preferences.userNodeForPackage(DesktopNotes.class);
    private final JTabbedPane folders = new JTabbedPane();
    private final JTabbedPane categories = new JTabbedPane();
    private final JTextField title = new JTextField();
    private final JTextArea body = new JTextArea();
    private final List<Entry> notes = new ArrayList<>();
    private final List<JList<Entry>> lists = new ArrayList<>();
    private final String[] names = {"Notes", "Archive", "Trash"};
    private final List<AbstractButton> editorActions = new ArrayList<>();
    private Entry active;
    private boolean refreshing;

    private static final class Entry {
        final Path path;
        final Properties data;
        Entry(Path path, Properties data) { this.path = path; this.data = data; }
        public String toString() { return data.getProperty("title", "").isBlank() ? "Untitled" : data.getProperty("title"); }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new DesktopNotes().open());
    }

    private void open() {
        try {
            Files.createDirectories(directory);
            try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.properties")) {
                for (Path file : files) {
                    Properties data = new Properties();
                    try (Reader reader = Files.newBufferedReader(file)) { data.load(reader); }
                    notes.add(new Entry(file, data));
                }
            }
        } catch (IOException | IllegalArgumentException error) { error(error); return; }
        notes.sort(Comparator.comparing(Entry::toString, String.CASE_INSENSITIVE_ORDER));
        JPanel home = tab("Home");
        action(home, "New", this::create);
        editorActions.add(action(home, "Save", () -> save()));
        JPanel edit = tab("Editor");
        JPopupMenu format = dropdown(edit, "Format");
        String[][] formats = {{"Heading","# ",""},{"Bold","**","**"},{"Italic","*","*"},{"Quote","> ",""},
                {"Bullet","- ",""},{"Number","1. ",""},{"Task","- [ ] ",""},{"Code","`","`"},{"Link","[","](url)"}};
        for (String[] item : formats) menuItem(format, item[0], () -> insert(item[1], item[2]));
        JPopupMenu tools = dropdown(edit, "Insert");
        menuItem(tools, "Date", () -> insert(java.time.LocalDate.now().toString(), ""));
        menuItem(tools, "Variable", () -> insert("name = ", ""));
        menuItem(tools, "Calculation", () -> insert("{{ ", " }}"));
        action(edit, "Evaluate", () -> {
            try {
                JTextArea preview = new JTextArea(new TemplateEngine().render(body.getText()), 16, 55);
                preview.setEditable(false);
                JOptionPane.showMessageDialog(frame, new JScrollPane(preview), "Calculation preview", JOptionPane.PLAIN_MESSAGE);
            } catch (IllegalArgumentException ex) { error(ex); }
        });
        for (Component control : edit.getComponents()) {
            if (control instanceof AbstractButton button) editorActions.add(button);
        }
        JPanel preferences = tab("Settings");
        JPopupMenu backup = dropdown(preferences, "Backup");
        menuItem(backup, "Import ZIP", () -> backup(true));
        menuItem(backup, "Export ZIP", () -> backup(false));
        JCheckBox dark = new JCheckBox("Dark mode", settings.getBoolean("dark", false));
        preferences.add(dark);
        dark.addActionListener(e -> { settings.putBoolean("dark", dark.isSelected()); theme(); });
        preferences.add(new JLabel("Text size"));
        JSpinner size = new JSpinner(new SpinnerNumberModel(settings.getInt("size", 16), 10, 40, 1));
        preferences.add(size);
        size.addChangeListener(e -> { settings.putInt("size", (int) size.getValue()); theme(); });
        for (String name : names) {
            JList<Entry> list = new JList<>(new DefaultListModel<>());
            lists.add(list);
            installNoteMenu(list);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            folders.addTab(name, new JScrollPane(list));
            list.addListSelectionListener(e -> {
                if (!refreshing && !e.getValueIsAdjusting() && list == current()) select(list.getSelectedValue());
            });
        }
        folders.addChangeListener(e -> { if (!refreshing) refresh(null); });
        JPanel editor = new JPanel(new BorderLayout(0, 8));
        editor.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        title.getAccessibleContext().setAccessibleName("Note title");
        body.getAccessibleContext().setAccessibleName("Note body");
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        editor.add(title, BorderLayout.NORTH);
        editor.add(new JScrollPane(body));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, folders, editor);
        split.setDividerLocation(265);
        frame.add(categories, BorderLayout.NORTH);
        frame.add(split);
        frame.setSize(960, 650);
        frame.setLocationByPlatform(true);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) { if (save()) frame.dispose(); }
        });
        frame.getRootPane().registerKeyboardAction(e -> save(), KeyStroke.getKeyStroke("control S"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        theme();
        refresh(null);
        frame.setVisible(true);
    }

    private JPanel tab(String name) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JScrollPane strip = new JScrollPane(panel, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        strip.setPreferredSize(new Dimension(200, 60));
        categories.addTab(name, strip);
        return panel;
    }

    private JButton action(JPanel group, String label, Runnable run) {
        JButton button = new JButton(label);
        button.addActionListener(e -> run.run());
        group.add(button);
        return button;
    }

    private JMenuItem menuItem(JPopupMenu menu, String label, Runnable run) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(event -> run.run());
        menu.add(item);
        return item;
    }

    private JPopupMenu dropdown(JPanel group, String label) {
        JButton button = new JButton(label + " ▾");
        JPopupMenu menu = new JPopupMenu();
        button.addActionListener(event -> {
            SwingUtilities.updateComponentTreeUI(menu);
            menu.show(button, 0, button.getHeight());
        });
        group.add(button);
        return menu;
    }

    private void installNoteMenu(JList<Entry> list) {
        list.addMouseListener(new MouseAdapter() {
            private void open(MouseEvent event) {
                if (!event.isPopupTrigger()) return;
                int index = list.locationToIndex(event.getPoint());
                if (index < 0 || !list.getCellBounds(index, index).contains(event.getPoint())) return;
                list.setSelectedIndex(index);
                showNoteMenu(list, event.getPoint());
            }
            @Override public void mousePressed(MouseEvent event) { open(event); }
            @Override public void mouseReleased(MouseEvent event) { open(event); }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke("shift F10"), "noteMenu");
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU, 0), "noteMenu");
        list.getActionMap().put("noteMenu", new AbstractAction() {
            public void actionPerformed(ActionEvent event) {
                int index = list.getSelectedIndex();
                if (index >= 0) showNoteMenu(list, list.indexToLocation(index));
            }
        });
    }

    private void showNoteMenu(JList<Entry> list, Point at) {
        if (active == null || active != list.getSelectedValue()) return;
        String folder = active.data.getProperty("folder");
        JPopupMenu menu = new JPopupMenu();
        if (folder.equals("Notes")) menuItem(menu, "Move to Archive", () -> move("Archive"));
        else menuItem(menu, "Restore to Notes", () -> move("Notes"));
        if (!folder.equals("Trash")) {
            menu.addSeparator();
            JMenuItem trash = menuItem(menu, "Move to Trash", () -> move("Trash"));
            trash.setForeground(settings.getBoolean("dark", false) ? new Color(255, 151, 151) : new Color(161, 41, 41));
        }
        menu.show(list, at.x, at.y);
    }

    private void insert(String prefix, String suffix) {
        if (active == null) return;
        String selected = body.getSelectedText();
        body.replaceSelection(prefix + (selected == null ? "" : selected) + suffix);
        body.requestFocusInWindow();
    }

    private JList<Entry> current() { return lists.get(folders.getSelectedIndex()); }

    private void refresh(Entry target) {
        if (!save()) return;
        refreshing = true;
        if (target != null) folders.setSelectedIndex(Arrays.asList(names).indexOf(target.data.getProperty("folder")));
        DefaultListModel<Entry> model = (DefaultListModel<Entry>) current().getModel();
        model.clear();
        for (Entry entry : notes)
            if (names[folders.getSelectedIndex()].equals(entry.data.getProperty("folder"))) model.addElement(entry);
        if (target != null) current().setSelectedValue(target, true);
        else if (!model.isEmpty()) current().setSelectedIndex(0);
        refreshing = false;
        select(current().getSelectedValue());
    }

    private void select(Entry entry) {
        if (active != entry && !save()) return;
        active = entry;
        for (AbstractButton button : editorActions) button.setEnabled(entry != null);
        title.setEnabled(entry != null);
        body.setEnabled(entry != null);
        title.setText(entry == null ? "" : entry.data.getProperty("title", ""));
        body.setText(entry == null ? "" : entry.data.getProperty("body", ""));
        body.setCaretPosition(0);
    }

    private void create() {
        if (!save()) return;
        Entry entry = new Entry(directory.resolve(UUID.randomUUID() + ".properties"), new Properties());
        entry.data.setProperty("folder", "Notes");
        entry.data.setProperty("title", "Untitled");
        if (!write(entry)) return;
        notes.add(0, entry);
        refresh(entry);
        title.requestFocusInWindow();
        title.selectAll();
    }

    private void move(String destination) {
        if (active == null || !save()) return;
        String previous = (String) active.data.setProperty("folder", destination);
        if (!write(active)) { active.data.setProperty("folder", previous); return; }
        refresh(null);
    }

    private boolean save() {
        if (active == null) return true;
        String oldTitle = active.data.getProperty("title", "");
        String oldBody = active.data.getProperty("body", "");
        if (title.getText().equals(oldTitle) && body.getText().equals(oldBody)) return true;
        active.data.setProperty("title", title.getText());
        active.data.setProperty("body", body.getText());
        if (!write(active)) {
            active.data.setProperty("title", oldTitle);
            active.data.setProperty("body", oldBody);
            return false;
        }
        folders.repaint();
        return true;
    }

    private boolean write(Entry entry) {
        try {
            Path temp = Files.createTempFile(directory, "save-", ".tmp");
            try {
                try (Writer writer = Files.newBufferedWriter(temp)) { entry.data.store(writer, null); }
                Files.move(temp, entry.path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temp); }
            return true;
        } catch (IOException ex) { error(ex); return false; }
    }

    private void backup(boolean importing) {
        if (!save()) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("notes.zip"));
        int answer = importing ? chooser.showOpenDialog(frame) : chooser.showSaveDialog(frame);
        if (answer != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        try {
            if (importing) {
                for (Note note : NotesZip.read(file.toFile())) {
                    Entry entry = new Entry(directory.resolve(note.id + ".properties"), new Properties());
                    entry.data.setProperty("folder", "Notes");
                    entry.data.setProperty("title", note.title);
                    entry.data.setProperty("body", note.body);
                    if (!write(entry)) break;
                    notes.add(entry);
                }
                folders.setSelectedIndex(0);
                refresh(null);
            } else {
                if (Files.exists(file) && JOptionPane.showConfirmDialog(frame, "Replace existing ZIP?",
                        "Export", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
                List<Note> exported = new ArrayList<>();
                for (Entry entry : notes) {
                    if (!"Trash".equals(entry.data.getProperty("folder")))
                        exported.add(Note.create(entry.toString(), entry.data.getProperty("body", "")));
                }
                Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "notes-", ".tmp");
                try {
                    try (OutputStream output = Files.newOutputStream(temp)) { NotesZip.write(output, exported); }
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(temp); }
            }
        } catch (IOException ex) { error(ex); }
    }

    private void theme() {
        boolean dark = settings.getBoolean("dark", false);
        Color background = dark ? new Color(44, 47, 50) : new Color(245, 245, 240);
        Color surface = dark ? new Color(33, 35, 37) : Color.WHITE;
        Color text = dark ? Color.WHITE : new Color(38, 39, 35);
        for (String type : new String[]{"PopupMenu","MenuItem","Panel","TabbedPane","Button","CheckBox","Label","Viewport","Spinner","ScrollPane","SplitPane","TextField","TextArea","List","FormattedTextField"}) {
            UIManager.put(type + ".background", new javax.swing.plaf.ColorUIResource(
                    type.matches("TextField|TextArea|List|FormattedTextField") ? surface : background));
            UIManager.put(type + ".foreground", new javax.swing.plaf.ColorUIResource(text));
        }
        UIManager.put("TabbedPane.selected", surface);
        UIManager.put("Button.gradient", null);
        SwingUtilities.updateComponentTreeUI(frame);
        body.setCaretColor(text);
        title.setCaretColor(text);
        body.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, settings.getInt("size", 16)));
        title.setFont(body.getFont().deriveFont(Font.BOLD, 20f));
    }

    private void error(Exception ex) {
        JOptionPane.showMessageDialog(frame, ex.getMessage(), "Noto Notes", JOptionPane.ERROR_MESSAGE);
    }
}
