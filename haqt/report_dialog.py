"""Local review UI and explicit opt-in public issue handoff for HAQt."""
from pathlib import Path
from PySide6.QtCore import QUrl
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import (QApplication, QDialog, QVBoxLayout, QHBoxLayout, QFormLayout,
    QLabel, QLineEdit, QPlainTextEdit, QPushButton, QCheckBox, QMessageBox, QFileDialog, QGridLayout)
try:
    from .diagnostics import issue_url, sanitize_user_text, ISSUE_BASE, MAX_REPORT_CHARS
except ImportError:  # standalone isolated staging tests
    from diagnostics import issue_url, sanitize_user_text, ISSUE_BASE, MAX_REPORT_CHARS

class ReportDialog(QDialog):
    """The user edits the exact review; only Send + explicit Yes opens a URL."""
    def __init__(self,parent,diag,*,compatibility=None,renderer=None,summary="",verbose_changed=None):
        super().__init__(parent)
        self.diag=diag;self.window=parent;self.compatibility=compatibility;self.renderer=renderer
        self.summary=summary;self.verbose_changed=verbose_changed
        self.setWindowTitle("HAQt Diagnostics · Send Bug Report")
        self.resize(min(700,max(260,parent.width()-16)) if parent else 700,min(640,max(360,parent.height()-20)) if parent else 640)
        outer=QVBoxLayout(self)
        explanation=QLabel(
            "Local diagnostics include technical counts, display geometry, Qt/platform details and "
            "bounded error categories. No credentials, server addresses, entity IDs, device names, "
            "private paths, dashboard configuration or JavaScript source are captured. "
            "You can edit the report below; don't add private details. Nothing is sent automatically.")
        explanation.setWordWrap(True);outer.addWidget(explanation)
        self.verbose=QCheckBox("Enable verbose local diagnostics")
        self.verbose.setChecked(diag.verbose);self.verbose.toggled.connect(self._toggle)
        outer.addWidget(self.verbose)
        form=QFormLayout();self.title=QLineEdit("HAQt layout or rendering issue")
        self.title.setMaxLength(160)
        self.title.setAccessibleName("Bug report title")
        form.addRow("Issue title",self.title);outer.addLayout(form)
        self.body=QPlainTextEdit();self.body.setAccessibleName("Editable report preview")
        self.body.setLineWrapMode(QPlainTextEdit.LineWrapMode.WidgetWidth)
        outer.addWidget(self.body,1)
        self.status=QLabel("Review the exact report before sharing.");self.status.setWordWrap(True);outer.addWidget(self.status)
        line=QGridLayout();columns=2 if parent and parent.width()<600 else 5
        for i,(name,slot) in enumerate((("Refresh snapshot",self._refresh),("Copy report",self._copy),
                          ("Save report…",self._save),("Send Bug Report…",self._send),("Close",self.reject))):
            b=QPushButton(name);b.setMinimumHeight(42);b.clicked.connect(slot);line.addWidget(b,i//columns,i%columns)
            if name=="Send Bug Report…":self.send_button=b
        outer.addLayout(line)
        self._load_report()

    def _toggle(self,value):
        self.diag.set_verbose(bool(value))
        if self.verbose_changed is not None:
            try:self.verbose_changed(bool(value))
            except Exception as exc:self.diag.log_exception(exc,"ui")
        self.status.setText("Verbose local diagnostics "+("enabled." if value else "disabled."))

    def _load_report(self):
        report=self.diag.make_report(app=QApplication.instance(),window=self.window,
            compatibility=self.compatibility,renderer=self.renderer,summary=self.summary)
        self.body.setPlainText(report);self.body.document().setModified(False)

    def _refresh(self):
        if self.body.document().isModified():
            if QMessageBox.question(self,"Refresh snapshot?","Replace your edited report with a new local diagnostic snapshot?",
                QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.Cancel)!=QMessageBox.StandardButton.Yes:
                return
        self._load_report();self.status.setText("Current layout and compatibility snapshot refreshed.")

    def _review(self):
        title=sanitize_user_text(self.title.text()).strip()[:160] or "HAQt bug report"
        raw=self.body.toPlainText()
        body=sanitize_user_text(raw)
        # Re-display the actual sanitized title/body before any external action.
        self.title.setText(title)
        if body!=raw:self.body.setPlainText(body)
        if body!=raw:self.status.setText("Potential private values removed. Review the sanitized text.")
        return title,body

    def _copy(self):
        title,body=self._review()
        QApplication.clipboard().setText(title+"\n\n"+body)
        self.status.setText("Sanitized report copied locally; nothing sent.")

    def _save(self):
        title,body=self._review()
        path,_=QFileDialog.getSaveFileName(self,"Save sanitized diagnostic report","haqt-bug-report.txt","Text files (*.txt)")
        if not path:return
        try:
            Path(path).write_text(title+"\n\n"+body,encoding="utf-8")
            self.status.setText("Sanitized report saved locally; nothing sent.")
        except (OSError,ValueError) as exc:
            self.diag.log_exception(exc,"ui");QMessageBox.warning(self,"Save failed","Could not save the report.")

    def _send(self):
        title,body=self._review()
        url,fallback=issue_url(title,body)
        if fallback:
            question=("This report is too long to prefill safely. With your permission, HAQt will copy the "
                      "reviewed report to your clipboard and open a GitHub issue form with only its title. "
                      "Paste the report manually and review it again before submitting. Continue?")
        else:
            question=("Open the HAQt GitHub issue form with the exact reviewed title and report above? "
                      "GitHub will receive that text in the prefill URL. You still control whether to submit the issue. "
                      "Do not proceed if the report contains private information.")
        if QMessageBox.question(self,"Open GitHub bug report?",question,
            QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.Cancel,
            QMessageBox.StandardButton.Cancel)!=QMessageBox.StandardButton.Yes:
            self.status.setText("Cancelled. Nothing sent.");return
        if fallback:QApplication.clipboard().setText(body)
        if QDesktopServices.openUrl(QUrl(url)):
            self.status.setText("Issue form opened. "+("Paste the copied report, then " if fallback else "")+"review and submit on GitHub when ready.")
        else:
            self.status.setText("Could not open your browser. Copy or save the reviewed report, then create an issue manually.")
            QMessageBox.information(self,"Browser unavailable","Open "+ISSUE_BASE+" manually. No issue was submitted.")

def report_dialog(parent,diag,*,compatibility=None,renderer=None,summary="",verbose_changed=None):
    """Show an editable local review dialog; no automatic network request."""
    return ReportDialog(parent,diag,compatibility=compatibility,renderer=renderer,
                        summary=summary,verbose_changed=verbose_changed).exec()
