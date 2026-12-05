package campuspet;

import javax.swing.*;
import javax.swing.text.View;
import java.awt.*;
import java.util.Arrays;

import static campuspet.Theme.*;

/** 포털 로그인에 필요한 입력과 피드백을 관리하고, 인증 작업을 CampusPet에 위임한다. */
final class LoginPage extends JPanel {
    private final JTextField account = new JTextField(24);
    private final JPasswordField password = new JPasswordField(24);
    private final JTextArea feedback = prose("", 0, 0);
    private final JButton submit;
    private final JCheckBox remember = checkBox("로그인 상태 유지");
    private final int formWidth;

    LoginPage(CampusPet app) {
        super(new GridBagLayout());
        submit = primary("로그인", () -> {
            String id = account.getText().strip();
            // 입력란은 제출 즉시 비운다. 비밀번호 배열은 실패하거나 인증이 끝날 때 지운다.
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
        submit.setPreferredSize(new Dimension(submit.getPreferredSize().width, 40));
        submit.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        // 학번에서 Enter를 누르면 비밀번호로 이동하고, 비밀번호에서는 버튼과 같은 경로로 제출한다.
        account.addActionListener(event -> password.requestFocusInWindow());
        password.addActionListener(event -> submit.doClick());

        JPanel card = surface(new BorderLayout(), 20);
        JPanel form = stack();
        JLabel title = label("학교 계정 로그인", 26, Font.BOLD, INK);
        JLabel hint = label("한국공학대 포털 계정으로 학사 기록을 가져옵니다.", 14, Font.PLAIN, MUTED);
        JLabel studentLabel = label("학번", 13, MEDIUM, INK);
        studentLabel.setLabelFor(account);
        JLabel passwordLabel = label("비밀번호", 13, MEDIUM, INK);
        passwordLabel.setLabelFor(password);
        account.setMaximumSize(new Dimension(Integer.MAX_VALUE, CONTROL + 2));
        password.setMaximumSize(new Dimension(Integer.MAX_VALUE, CONTROL + 2));
        feedback.setFont(type(13, Font.PLAIN));
        feedback.setForeground(RED);
        feedback.setFocusable(false);
        feedback.setVisible(false);
        feedback.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        Component rememberGap = Box.createVerticalStrut(6);
        JPanel rememberRow = row(0, remember);
        // 기존 연결을 보관할 수 있는 Windows 환경에서만 선택지를 제공한다.
        boolean canRemember = SavedSchoolLogin.supported();
        remember.setToolTipText("학번과 비밀번호를 이 Windows 계정에 암호화해 저장하고, 연결이 만료되면 다시 로그인합니다.");
        remember.getAccessibleContext().setAccessibleDescription(remember.getToolTipText());
        rememberRow.setVisible(canRemember);
        rememberGap.setVisible(canRemember);
        for (Component element : new Component[]{title, Box.createVerticalStrut(6), hint, Box.createVerticalStrut(26),
                studentLabel, Box.createVerticalStrut(6), account, Box.createVerticalStrut(14),
                passwordLabel, Box.createVerticalStrut(6), password, Box.createVerticalStrut(22), feedback, submit,
                rememberGap, rememberRow}) {
            if (element instanceof JComponent component) component.setAlignmentX(Component.LEFT_ALIGNMENT);
            form.add(element);
        }
        GridBagConstraints center = new GridBagConstraints();
        center.ipadx = 50;
        formWidth = form.getPreferredSize().width + center.ipadx;
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 0, 10));
        card.add(form);
        add(card, center);
    }

    void focusAccount() { account.requestFocusInWindow(); }

    /** 인증 중에는 입력을 잠가 진행 중인 요청과 새 입력이 섞이지 않게 한다. */
    void setBusy(boolean busy) {
        if (busy) setFeedback("");
        submit.setEnabled(!busy);
        account.setEnabled(!busy);
        password.setEnabled(!busy);
        remember.setEnabled(!busy);
    }

    void showError(String message) {
        setFeedback(message);
    }

    /** 설명을 고정된 너비에서 줄바꿈하고, 문구가 비어 있으면 높이도 없앤다. */
    private void setFeedback(String message) {
        feedback.setText(message);
        if (!message.isEmpty()) {
            View text = feedback.getUI().getRootView(feedback);
            text.setSize(formWidth, Short.MAX_VALUE);
            int height = (int) Math.ceil(text.getPreferredSpan(View.Y_AXIS)) + feedback.getInsets().bottom;
            feedback.setPreferredSize(new Dimension(0, height));
            feedback.setMaximumSize(new Dimension(formWidth, height));
        }
        feedback.setVisible(!message.isEmpty());
        revalidate();
    }

    /** 로그인 화면으로 돌아갈 때 이전 계정과 저장 여부를 입력란에 남기지 않는다. */
    void clear() {
        account.setText("");
        password.setText("");
        remember.setSelected(false);
        setFeedback("");
    }
}
