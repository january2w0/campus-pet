package campuspet;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;

import static campuspet.Theme.*;

final class LoginPage extends JPanel {
    private final JTextField account = new JTextField(24);
    private final JPasswordField password = new JPasswordField(24);
    private final JLabel feedback = label(" ", 13, Font.PLAIN, MUTED);
    private final JButton submit;
    private final JCheckBox remember = new JCheckBox("이 Windows 사용자에게 학교 계정 저장");
    private final JButton savedSignIn;
    private final JButton forget;
    private final JPanel savedActions;

    LoginPage(CampusPet app) {
        super(new GridBagLayout());
        submit = primary("로그인", () -> {
            String id = account.getText().strip();
            char[] secret = password.getPassword();
            password.setText("");
            if (id.isEmpty() || secret.length == 0) {
                Arrays.fill(secret, '\0');
                showError("학번과 비밀번호를 입력해 주세요.");
                (id.isEmpty() ? account : password).requestFocusInWindow();
                return;
            }
            app.signIn(id, secret, remember.isSelected());
        });
        remember.setVisible(SavedSchoolLogin.supported());
        savedSignIn = button("저장된 계정으로 로그인", app::signInSaved);
        forget = button("저장 해제", null, ButtonVariant.GHOST, app::forgetSavedLogin);
        savedActions = bar(savedSignIn, forget);
        savedActions.setVisible(false);
        submit.setPreferredSize(new Dimension(submit.getPreferredSize().width, 40));
        submit.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        account.addActionListener(event -> password.requestFocusInWindow());
        password.addActionListener(event -> submit.doClick());

        JPanel card = surface(new BorderLayout(), 30);
        JPanel form = stack();
        JLabel title = label("학교 계정 로그인", 26, Font.BOLD, INK);
        JLabel hint = label("한국공학대 포털 계정으로 학사 기록을 가져옵니다.", 14, Font.PLAIN, MUTED);
        JLabel studentLabel = label("학번", 13, MEDIUM, INK);
        studentLabel.setLabelFor(account);
        JLabel passwordLabel = label("비밀번호", 13, MEDIUM, INK);
        passwordLabel.setLabelFor(password);
        account.setMaximumSize(new Dimension(Integer.MAX_VALUE, CONTROL + 2));
        password.setMaximumSize(new Dimension(Integer.MAX_VALUE, CONTROL + 2));
        feedback.setMinimumSize(new Dimension(0, 20));
        for (Component element : new Component[]{title, Box.createVerticalStrut(6), hint, Box.createVerticalStrut(26),
                studentLabel, Box.createVerticalStrut(6), account, Box.createVerticalStrut(14),
                passwordLabel, Box.createVerticalStrut(6), password, Box.createVerticalStrut(10), remember,
                feedback, Box.createVerticalStrut(12), submit, savedActions}) {
            if (element instanceof JComponent component) component.setAlignmentX(Component.LEFT_ALIGNMENT);
            form.add(element);
        }
        savedActions.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        card.add(form);
        GridBagConstraints center = new GridBagConstraints();
        center.ipadx = 50;
        add(card, center);
    }

    void focusAccount() { account.requestFocusInWindow(); }

    void setSavedLogin(boolean available) { savedActions.setVisible(available); }

    void setBusy(boolean busy) {
        if (busy) feedback.setText(" ");
        submit.setEnabled(!busy);
        account.setEnabled(!busy);
        password.setEnabled(!busy);
        remember.setEnabled(!busy);
        savedSignIn.setEnabled(!busy);
        forget.setEnabled(!busy);
    }

    void showError(String message) {
        feedback.setForeground(RED);
        feedback.setText("<html><body style='width: 285px'>" + message.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;") + "</body></html>");
        revalidate();
    }

    void clear() {
        account.setText("");
        password.setText("");
        remember.setSelected(false);
        feedback.setText(" ");
    }
}
