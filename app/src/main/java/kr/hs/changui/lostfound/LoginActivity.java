package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.kakao.sdk.auth.model.OAuthToken;
import com.kakao.sdk.common.model.ClientError;
import com.kakao.sdk.common.model.ClientErrorCause;
import com.kakao.sdk.user.UserApiClient;

import java.util.concurrent.Executor;

import kotlin.Unit;
import kotlin.jvm.functions.Function2;

/**
 * 로그인 모달. 이메일 로그인, Google·카카오 로그인, 이메일 회원가입, 비밀번호 찾기, 비밀번호 변경을
 * 카드 하나에서 모드만 바꿔 보여 줍니다. 가입·로그인은 모두 선택이에요.
 */
public class LoginActivity extends Activity {
    static final String EXTRA_MODE = "mode";
    static final String EXTRA_FIRST = "first";
    static final String LOGIN = "login";
    static final String SIGNUP = "signup";
    static final String RESET = "reset";
    static final String PASSWORD = "password";

    private static final int EMAIL_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
    private static final int PASSWORD_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;

    private Repo repo;
    private String mode;
    private final EditText[] fields = new EditText[3];
    private final View[] boxes = new View[3];
    private final TextView[] labels = new TextView[3];
    private final ImageView[] icons = new ImageView[3];
    private final ImageButton[] eyes = new ImageButton[3];
    private TextView error;
    private TextView done;
    private Button main;
    private boolean finished;
    private android.widget.CheckBox consentAll;
    private android.widget.CheckBox[] consents;
    private boolean busy;
    /** 앱을 처음 열었을 때 띄운 창이면 환영 문구와 '로그인 없이 시작하기'를 보여 줍니다. */
    private boolean first;

    static void open(Context c, String mode) {
        c.startActivity(new Intent(c, LoginActivity.class).putExtra(EXTRA_MODE, mode));
    }

    static void openFirst(Context c) {
        c.startActivity(new Intent(c, LoginActivity.class).putExtra(EXTRA_MODE, LOGIN).putExtra(EXTRA_FIRST, true));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        repo = Repo.get(this);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (savedInstanceState != null) mode = savedInstanceState.getString(EXTRA_MODE, mode);
        if (mode == null) mode = LOGIN;
        first = getIntent().getBooleanExtra(EXTRA_FIRST, false);
        Ui.fitSystemBars(findViewById(R.id.root), findViewById(R.id.root));

        int[] fieldIds = {R.id.field1, R.id.field2, R.id.field3};
        int[] boxIds = {R.id.box1, R.id.box2, R.id.box3};
        int[] labelIds = {R.id.label1, R.id.label2, R.id.label3};
        int[] iconIds = {R.id.icon1, R.id.icon2, R.id.icon3};
        int[] eyeIds = {R.id.eye1, R.id.eye2, R.id.eye3};
        for (int i = 0; i < 3; i++) {
            fields[i] = findViewById(fieldIds[i]);
            boxes[i] = findViewById(boxIds[i]);
            labels[i] = findViewById(labelIds[i]);
            icons[i] = findViewById(iconIds[i]);
            eyes[i] = findViewById(eyeIds[i]);
            final int index = i;
            eyes[i].setOnClickListener(v -> togglePassword(index));
            fields[i].setOnEditorActionListener((v, id, ev) -> {
                if (id == EditorInfo.IME_ACTION_DONE) {
                    submit();
                    return true;
                }
                return false;
            });
        }
        error = findViewById(R.id.login_error);
        done = findViewById(R.id.login_done);
        main = findViewById(R.id.btn_main);

        // 넓은 화면(태블릿)에서는 카드 너비를 440dp로 묶습니다.
        View card = findViewById(R.id.card);
        float widthDp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        if (widthDp > 480) {
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            lp.width = Ui.dp(this, 440);
            card.setLayoutParams(lp);
        }
        findViewById(R.id.outside).setOnClickListener(v -> finish());
        findViewById(R.id.root).setOnClickListener(v -> finish());
        findViewById(R.id.btn_close).setOnClickListener(v -> finish());
        findViewById(R.id.btn_skip).setOnClickListener(v -> finish());
        findViewById(R.id.btn_google).setOnClickListener(v -> googleLogin());
        findViewById(R.id.btn_kakao).setOnClickListener(v -> kakaoLogin());
        findViewById(R.id.btn_forgot).setOnClickListener(v -> setMode(RESET));
        setupConsent();
        findViewById(R.id.bottom_link).setOnClickListener(v -> {
            if (LOGIN.equals(mode)) setMode(SIGNUP);
            else if (SIGNUP.equals(mode) || RESET.equals(mode)) setMode(LOGIN);
        });
        main.setOnClickListener(v -> {
            if (finished) finish();
            else submit();
        });
        setup();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(EXTRA_MODE, mode);
    }

    private void setMode(String m) {
        mode = m;
        finished = false;
        for (EditText f : fields) f.setText("");
        setup();
        fields[0].requestFocus();
    }

    private void setup() {
        boolean login = LOGIN.equals(mode);
        String title;
        String sub;
        String button;
        CharSequence bottom = null;
        switch (mode) {
            case SIGNUP:
                title = "회원가입";
                sub = "지금 쓰던 글과 대화는 그대로 남아요.\n가입하면 인증 메일을 보내 드려요.";
                field(0, "이메일", "이메일 주소를 입력하세요", EMAIL_TYPE, R.drawable.ic_mail);
                field(1, "비밀번호", "영문+숫자 8자 이상", PASSWORD_TYPE, R.drawable.ic_lock);
                field(2, "비밀번호 확인", "한 번 더 입력하세요", PASSWORD_TYPE, R.drawable.ic_lock);
                button = "가입하고 인증 메일 받기";
                bottom = link("이미 계정이 있으신가요?", "로그인");
                break;
            case RESET:
                title = "비밀번호 찾기";
                sub = "가입한 이메일을 적으면\n비밀번호를 새로 만드는 메일을 보내 드려요.";
                field(0, "이메일", "이메일 주소를 입력하세요", EMAIL_TYPE, R.drawable.ic_mail);
                hideField(1);
                hideField(2);
                button = "재설정 메일 받기";
                bottom = link("비밀번호가 생각났나요?", "로그인");
                break;
            case PASSWORD:
                title = "비밀번호 변경";
                sub = "지금 비밀번호를 확인한 뒤 새 비밀번호로 바꿔요.";
                field(0, "지금 비밀번호", "지금 비밀번호를 입력하세요", PASSWORD_TYPE, R.drawable.ic_lock);
                field(1, "새 비밀번호", "영문+숫자 8자 이상", PASSWORD_TYPE, R.drawable.ic_lock);
                field(2, "새 비밀번호 확인", "한 번 더 입력하세요", PASSWORD_TYPE, R.drawable.ic_lock);
                button = "변경하기";
                break;
            default:
                title = first ? "반가워요" : "다시 만나서 반가워요";
                sub = first
                        ? "로그인해 두면 휴대폰을 바꾸거나 웹에서도 내 글과 대화를 이어서 볼 수 있어요. 로그인하지 않아도 바로 쓸 수 있어요."
                        : hasAnonymousData()
                        ? "다른 기기에서 가입한 계정으로 로그인하면, 지금 익명으로 올린 글과 대화는 이 휴대폰에서 더 이상 보이지 않아요."
                        : "계정에 로그인하고 글과 대화를 어디서든 이어서 보세요.";
                field(0, "이메일", "이메일 주소를 입력하세요", EMAIL_TYPE, R.drawable.ic_mail);
                field(1, "비밀번호", "비밀번호를 입력하세요", PASSWORD_TYPE, R.drawable.ic_lock);
                hideField(2);
                button = "로그인";
                bottom = link("아직 계정이 없으신가요?", "회원가입");
        }
        ((TextView) findViewById(R.id.login_title)).setText(title);
        ((TextView) findViewById(R.id.login_sub)).setText(sub);
        main.setText(button);
        main.setEnabled(true);
        findViewById(R.id.btn_forgot).setVisibility(login ? View.VISIBLE : View.GONE);
        findViewById(R.id.sns_group).setVisibility(login ? View.VISIBLE : View.GONE);
        findViewById(R.id.consent_box).setVisibility(SIGNUP.equals(mode) ? View.VISIBLE : View.GONE);
        if (SIGNUP.equals(mode)) {
            consentAll.setChecked(false);
            for (android.widget.CheckBox c : consents) c.setChecked(false);
            main.setEnabled(false);
        }
        TextView bottomLink = findViewById(R.id.bottom_link);
        bottomLink.setVisibility(bottom == null ? View.GONE : View.VISIBLE);
        if (bottom != null) bottomLink.setText(bottom);
        findViewById(R.id.btn_skip).setVisibility(first && login ? View.VISIBLE : View.GONE);
        String last = repo.lastLogin();
        findViewById(R.id.recent_google).setVisibility("google".equals(last) ? View.VISIBLE : View.GONE);
        findViewById(R.id.recent_kakao).setVisibility("kakao".equals(last) ? View.VISIBLE : View.GONE);
        done.setVisibility(View.GONE);
        error.setVisibility(View.GONE);

        // 키보드 '다음'으로 칸을 넘기고, 마지막 칸에서 '완료'를 누르면 바로 제출합니다.
        int lastIndex = boxes[2].getVisibility() == View.VISIBLE ? 2 : boxes[1].getVisibility() == View.VISIBLE ? 1 : 0;
        for (int i = 0; i < 3; i++) {
            fields[i].setImeOptions(i == lastIndex ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        }
    }

    // ---- 약관 동의 ----

    private void setupConsent() {
        consentAll = findViewById(R.id.c_all);
        consents = new android.widget.CheckBox[] {findViewById(R.id.c_terms), findViewById(R.id.c_privacy), findViewById(R.id.c_age)};
        consentAll.setOnClickListener(v -> {
            for (android.widget.CheckBox c : consents) c.setChecked(consentAll.isChecked());
            syncConsent();
        });
        for (android.widget.CheckBox c : consents) c.setOnClickListener(v -> syncConsent());
        // [필수] 표시는 강조색으로
        for (android.widget.CheckBox c : consents) {
            String t = c.getText().toString();
            int i = t.indexOf("[필수]");
            if (i < 0) continue;
            SpannableStringBuilder sb = new SpannableStringBuilder(t);
            sb.setSpan(new ForegroundColorSpan(getColor(R.color.accent)), i, i + 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), i, i + 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            c.setText(sb);
        }
        findViewById(R.id.view_terms).setOnClickListener(v -> Legal.show(this, Legal.TERMS));
        findViewById(R.id.view_privacy).setOnClickListener(v -> Legal.show(this, Legal.PRIVACY));

        // 로그인 창: Google·카카오로 처음 로그인하면 가입이라는 안내와 약관 링크
        TextView notice = findViewById(R.id.legal_notice);
        SpannableStringBuilder s = new SpannableStringBuilder("Google·카카오로 처음 로그인하면 가입돼요. 계속하면 ");
        appendLink(s, "이용약관", Legal.TERMS);
        s.append("과 ");
        appendLink(s, "개인정보 처리방침", Legal.PRIVACY);
        s.append("에 동의하게 돼요.");
        notice.setText(s);
        notice.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        notice.setHighlightColor(android.graphics.Color.TRANSPARENT);
    }

    private void appendLink(SpannableStringBuilder s, String label, String kind) {
        int start = s.length();
        s.append(label);
        s.setSpan(new android.text.style.ClickableSpan() {
            @Override
            public void onClick(View w) {
                Legal.show(LoginActivity.this, kind);
            }

            @Override
            public void updateDrawState(android.text.TextPaint ds) {
                ds.setColor(getColor(R.color.text2));
                ds.setUnderlineText(true);
            }
        }, start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private boolean agreed() {
        for (android.widget.CheckBox c : consents) if (!c.isChecked()) return false;
        return true;
    }

    private void syncConsent() {
        consentAll.setChecked(agreed());
        if (SIGNUP.equals(mode) && !finished && !busy) main.setEnabled(agreed());
    }

    private CharSequence link(String question, String action) {
        SpannableStringBuilder s = new SpannableStringBuilder(question + "  ");
        int start = s.length();
        s.append(action);
        s.setSpan(new ForegroundColorSpan(getColor(R.color.accent)), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new StyleSpan(Typeface.BOLD), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new UnderlineSpan(), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private void field(int i, String label, String hint, int type, int icon) {
        labels[i].setVisibility(View.VISIBLE);
        boxes[i].setVisibility(View.VISIBLE);
        labels[i].setText(label);
        icons[i].setImageResource(icon);
        EditText e = fields[i];
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(type); // setSingleLine 다음에 해야 비밀번호가 가려집니다.
        e.setTypeface(Typeface.DEFAULT); // 비밀번호 칸의 고정폭 글꼴 대신 기본 글꼴
        boolean password = type == PASSWORD_TYPE;
        eyes[i].setVisibility(password ? View.VISIBLE : View.GONE);
        eyes[i].setImageResource(R.drawable.ic_eye_off);
        eyes[i].setContentDescription("비밀번호 보기");
    }

    private void hideField(int i) {
        labels[i].setVisibility(View.GONE);
        boxes[i].setVisibility(View.GONE);
    }

    private void togglePassword(int i) {
        EditText e = fields[i];
        boolean hidden = e.getTransformationMethod() instanceof PasswordTransformationMethod;
        e.setTransformationMethod(hidden ? HideReturnsTransformationMethod.getInstance()
                : PasswordTransformationMethod.getInstance());
        e.setTypeface(Typeface.DEFAULT);
        e.setSelection(e.getText().length());
        eyes[i].setImageResource(hidden ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        eyes[i].setContentDescription(hidden ? "비밀번호 숨기기" : "비밀번호 보기");
    }

    private boolean hasAnonymousData() {
        if (repo.accountEmail() != null || repo.googleEmail() != null || repo.kakaoLinked()) return false;
        if (!repo.chats().isEmpty()) return true;
        for (Report r : repo.items()) if (r.isMine(repo.uid())) return true;
        return false;
    }

    private String text(int i) {
        return fields[i].getText().toString().trim();
    }

    private void showError(String message) {
        error.setText(message);
        error.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    private void setBusy(boolean on, String label) {
        busy = on;
        main.setEnabled(!on);
        main.setText(on ? "확인하는 중…" : label);
    }

    private void showDone(String message) {
        finished = true;
        done.setText(message);
        done.setVisibility(View.VISIBLE);
        for (int i = 0; i < 3; i++) hideField(i);
        findViewById(R.id.btn_forgot).setVisibility(View.GONE);
        findViewById(R.id.sns_group).setVisibility(View.GONE);
        error.setVisibility(View.GONE);
        main.setEnabled(true);
        main.setText("확인");
        Ui.hideKeyboard(main);
    }

    static boolean validEmail(String s) {
        return s.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") && s.length() <= 100;
    }

    /** 8자 이상, 영문과 숫자를 모두 넣어야 합니다. */
    static String passwordProblem(String pw) {
        if (pw.length() < 8) return "비밀번호는 8자 이상으로 만들어 주세요.";
        if (!pw.matches(".*[A-Za-z].*") || !pw.matches(".*[0-9].*")) return "비밀번호에 영문과 숫자를 함께 넣어 주세요.";
        return null;
    }

    private void submit() {
        if (busy) return;
        if (repo.uid() == null) {
            showError("서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요.");
            repo.start();
            return;
        }
        showError(null);
        String a = text(0), b = text(1), c = text(2);
        String label = main.getText().toString();
        switch (mode) {
            case SIGNUP: {
                if (!agreed()) { showError("필수 항목에 모두 동의해 주세요."); return; }
                if (!validEmail(a)) { showError("이메일 주소를 확인해 주세요."); return; }
                String p = passwordProblem(b);
                if (p != null) { showError(p); return; }
                if (!b.equals(c)) { showError("비밀번호 확인이 달라요."); return; }
                setBusy(true, label);
                repo.signUpEmail(a, b, (r, e) -> {
                    setBusy(false, label);
                    if (e != null) { showError(e); return; }
                    repo.setLastLogin("email");
                    repo.recordConsent("email");
                    showDone(a + " 메일함에서 '이메일을 인증하세요' 메일의 링크를 눌러 주세요. 인증을 마치면 '이용 방법 › 내 정보'에서 '인증 확인'을 누르면 돼요.\n\n메일이 안 보이면 스팸함도 확인해 주세요.");
                });
                break;
            }
            case RESET: {
                if (!validEmail(a)) { showError("이메일 주소를 확인해 주세요."); return; }
                setBusy(true, label);
                repo.sendPasswordReset(a, (r, e) -> {
                    setBusy(false, label);
                    if (e != null) { showError(e); return; }
                    showDone("가입된 이메일이라면 " + a + "로 비밀번호 재설정 메일을 보냈어요. 메일의 링크에서 새 비밀번호를 만든 뒤 로그인해 주세요.");
                });
                break;
            }
            case PASSWORD: {
                if (a.isEmpty()) { showError("지금 비밀번호를 적어 주세요."); return; }
                String p = passwordProblem(b);
                if (p != null) { showError(p); return; }
                if (!b.equals(c)) { showError("새 비밀번호 확인이 달라요."); return; }
                if (a.equals(b)) { showError("지금과 다른 비밀번호로 만들어 주세요."); return; }
                setBusy(true, label);
                repo.changePassword(a, b, (r, e) -> {
                    setBusy(false, label);
                    if (e != null) { showError(e); return; }
                    Ui.toast(this, "비밀번호를 바꿨어요.");
                    finish();
                });
                break;
            }
            default: {
                if (!validEmail(a)) { showError("이메일 주소를 확인해 주세요."); return; }
                if (b.isEmpty()) { showError("비밀번호를 적어 주세요."); return; }
                setBusy(true, label);
                repo.signInEmail(a, b, (r, e) -> {
                    setBusy(false, label);
                    if (e != null) { showError(e); return; }
                    if ("unverified".equals(r)) {
                        showDone("아직 인증하지 않은 계정이에요. " + a + "로 인증 메일을 다시 보냈어요. 메일의 링크를 누른 뒤 다시 로그인해 주세요.");
                        return;
                    }
                    repo.setLastLogin("email");
                    Ui.toast(this, "로그인했어요.");
                    finish();
                });
            }
        }
    }

    // ---- Google ----

    private void googleLogin() {
        if (repo.uid() == null) { showError("서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요."); return; }
        CredentialManager manager = CredentialManager.Companion.create(this);
        GetSignInWithGoogleOption option =
                new GetSignInWithGoogleOption.Builder(getString(R.string.default_web_client_id)).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();
        Executor onUi = this::runOnUiThread;
        manager.getCredentialAsync(this, request, new CancellationSignal(), onUi,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        Credential c = response.getCredential();
                        if (c instanceof CustomCredential
                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                            String token = GoogleIdTokenCredential.Companion.createFrom(c.getData()).getIdToken();
                            String label = main.getText().toString();
                            setBusy(true, label);
                            repo.linkGoogle(token, (result, err) -> {
                                setBusy(false, label);
                                onGoogleResult(result, err);
                            });
                        } else {
                            showError("Google 계정 정보를 받지 못했어요.");
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) return;
                        showError(e instanceof NoCredentialException
                                ? "이 휴대폰에 등록된 Google 계정이 없어요. 휴대폰 설정에서 계정을 추가해 주세요."
                                : "Google 로그인을 열지 못했어요.");
                    }
                });
    }

    private void onGoogleResult(String result, String err) {
        if (isFinishing()) return;
        if (err != null) {
            showError(err);
        } else if ("collision".equals(result)) {
            new AlertDialog.Builder(this)
                    .setTitle("이미 쓰던 계정이에요")
                    .setMessage("이 Google 계정은 다른 기기나 웹에서 이미 쓰던 계정이에요. 그 계정으로 바꾸면 그 계정의 글과 대화가 보이고, 지금 익명으로 올린 글과 대화는 이 휴대폰에서 더 이상 보이지 않아요.")
                    .setPositiveButton("그 계정으로 바꾸기", (d, w) -> repo.switchToGoogle((r, e) -> {
                        if (e != null) { showError(e); return; }
                        repo.setLastLogin("google");
                        repo.recordConsent("google");
                        Ui.toast(this, "Google 계정으로 바꿨어요.");
                        finish();
                    }))
                    .setNegativeButton("취소", null)
                    .show();
        } else {
            repo.setLastLogin("google");
            repo.recordConsent("google");
            Ui.toast(this, "Google 계정으로 로그인했어요. 지금 글과 대화는 그대로예요.");
            finish();
        }
    }

    // ---- 카카오 ----

    private void kakaoLogin() {
        if (!LostFoundApp.kakaoReady(this)) {
            showError("카카오 로그인은 준비 중이에요. Google이나 이메일로 먼저 이용해 주세요.");
            return;
        }
        if (repo.uid() == null) { showError("서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요."); return; }
        UserApiClient client = UserApiClient.getInstance();
        Function2<OAuthToken, Throwable, Unit> account = (token, e) -> {
            if (e != null) {
                if (!isCancel(e)) showError("카카오 로그인을 하지 못했어요.");
            } else if (token != null) {
                onKakaoToken(token.getAccessToken());
            }
            return Unit.INSTANCE;
        };
        if (client.isKakaoTalkLoginAvailable(this)) {
            client.loginWithKakaoTalk(this, (token, e) -> {
                if (e != null) {
                    // 카카오톡에 로그인돼 있지 않으면 카카오 계정 로그인으로 넘어갑니다.
                    if (!isCancel(e)) client.loginWithKakaoAccount(this, account);
                } else if (token != null) {
                    onKakaoToken(token.getAccessToken());
                }
                return Unit.INSTANCE;
            });
        } else {
            client.loginWithKakaoAccount(this, account);
        }
    }

    private static boolean isCancel(Throwable e) {
        return e instanceof ClientError && ((ClientError) e).getReason() == ClientErrorCause.Cancelled;
    }

    private void onKakaoToken(String accessToken) {
        String label = main.getText().toString();
        setBusy(true, label);
        Ui.toast(this, "카카오 계정을 확인하고 있어요. 처음에는 30초쯤 걸릴 수 있어요.");
        repo.signInKakao(accessToken, (r, e) -> {
            setBusy(false, label);
            if (e != null) { showError(e); return; }
            repo.recordConsent("kakao");
            Ui.toast(this, "switched".equals(r) ? "카카오로 쓰던 계정으로 바꿨어요." : "카카오 계정으로 로그인했어요.");
            finish();
        });
    }
}
