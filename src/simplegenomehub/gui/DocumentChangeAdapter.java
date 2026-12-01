package simplegenomehub.gui;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * One-method view of {@link DocumentListener} for the many small "revalidate when the text
 * changes" hooks in dialogs ({@code JTextField.getDocument().addDocumentListener(...)}).
 */
abstract class DocumentChangeAdapter implements DocumentListener {

    @Override
    public final void insertUpdate(DocumentEvent event) {
        changed();
    }

    @Override
    public final void removeUpdate(DocumentEvent event) {
        changed();
    }

    @Override
    public final void changedUpdate(DocumentEvent event) {
        changed();
    }

    /** Called for inserts, removals and attribute changes. */
    public abstract void changed();
}
