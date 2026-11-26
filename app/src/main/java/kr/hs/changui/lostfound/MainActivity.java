package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.ArrayList;
import java.util.List;

/** 처음 화면. 아래 탭으로 홈 / 습득물 / 분실물 / 채팅 / 내 정보를 오갑니다. */
public class MainActivity extends Activity implements Repo.Listener {
    static final String EXTRA_TAB = "tab";
    static final int TAB_HOME = 0;
    static final int TAB_FOUND = 1;
    static final int TAB_LOST = 2;
    static final int TAB_CHATS = 3;
    static final int TAB_ME = 4;

    private static final int[] NAV_ICONS = {
            R.drawable.ic_home, R.drawable.ic_box, R.drawable.ic_search, R.drawable.ic_chat, R.drawable.ic_info};

    /** 이용 방법 탭: 학생이 상황별로 따라 하는 순서. 첫 칸이 제목, 나머지가 항목입니다. */
    static final String[][] GUIDE = {
            {"물건을 잃어버렸다면",
                    "'습득물' 탭에서 누가 이미 주워서 올려 두었는지 먼저 찾아보세요. 위쪽 종류 버튼이나 검색으로 좁힐 수 있어요.",
                    "없으면 홈의 '분실물 신고'를 눌러 물건 이름, 종류, 잃어버린 장소와 날짜를 적어 올려요. 비슷한 사진이 있으면 같이 올리면 좋아요.",
                    "내가 올린 글 아래 '비슷한 습득물'을 가끔 확인해 보세요. 비슷한 물건이 올라오면 거기에 보여요.",
                    "내 물건 같으면 '제 물건이에요 · 채팅'을 눌러 주운 사람과 이야기하고, 채팅방 메뉴의 '약속 잡기'로 만날 장소와 시간을 정해요.",
                    "돌려받았으면 내 글에서 '찾았어요'를 눌러 주세요. 다른 친구들이 헷갈리지 않아요."},
            {"물건을 주웠다면",
                    "지갑, 휴대폰 같은 귀중품은 먼저 담임 선생님이나 교무실에 맡겨요.",
                    "홈의 '습득물 등록'에서 물건 사진을 찍고, 주운 장소와 맡겨 둔 곳을 적어 올려요.",
                    "주인이 채팅을 보내면 아래 '채팅' 탭에 빨간 점이 생겨요. 돌려줄 장소와 시간을 정해요.",
                    "돌려줬으면 글이나 채팅방 메뉴에서 '주인에게 돌려줬어요'를 눌러 주세요."},
            {"채팅할 때 지켜 주세요",
                    "전화번호, 주소, 학번 같은 개인정보는 보내지 마세요.",
                    "괴롭힘이나 사기를 막기 위해 운영자가 모든 대화를 확인할 수 있어요.",
                    "만날 때는 교무실 앞처럼 사람이 많은 학교 안 장소에서 만나요.",
                    "불쾌한 말을 들었다면 채팅방 오른쪽 위 메뉴에서 신고하거나 차단할 수 있어요."},
            {"자주 묻는 질문",
                    "로그인해야 하나요? 아니요. 앱을 열면 익명 계정이 자동으로 만들어져서 바로 쓸 수 있어요. 원하면 아래 '계정'에서 이메일로 가입하거나 Google·카카오로 로그인할 수 있어요.",
                    "운영자가 채팅을 볼 수 있나요? 네. 괴롭힘이나 사기를 막기 위해 운영자는 모든 대화를 읽을 수 있어요. 대화에 끼어들거나 메시지를 보내지는 않아요.",
                    "닉네임은 어떻게 바꾸나요? 아래 '내 정보'에서 바꿀 수 있어요. 실명이나 학번은 쓰지 마세요.",
                    "앱을 지우면 어떻게 되나요? 가입하지 않았다면 익명 계정과 대화 목록이 사라져요. 이메일·Google·카카오로 로그인해 두면 다시 로그인해서 이어서 쓸 수 있어요.",
                    "비밀번호를 잊었다면요? 아래 '계정'을 눌러 로그인 화면의 '비밀번호 찾기'에서 재설정 메일을 받을 수 있어요. 로그인한 뒤에는 '비밀번호 변경'으로 바꿀 수 있어요."},
    };
    private static final int[] NAV_LABELS = {
            R.string.nav_home, R.string.nav_found, R.string.nav_lost, R.string.nav_chat, R.string.nav_me};

    private Repo repo;
    private View[] pages;
    private final View[] navItems = new View[5];
    private ListPage foundPage;
    private ListPage lostPage;
    private View homePage;
    private View chatsPage;
    private View mePage;
    private final ChatAdapter chatAdapter = new ChatAdapter();
    private int tab = TAB_HOME;
    private Object backCallback;
    private boolean legacyAsked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        repo = Repo.get(this);
        Ui.fitSystemBars(findViewById(R.id.root), findViewById(R.id.bottom_nav));

        FrameLayout container = findViewById(R.id.pages);
        LayoutInflater inflater = getLayoutInflater();
        homePage = inflater.inflate(R.layout.page_home, container, false);
        foundPage = new ListPage(this, container, Report.FOUND);
        lostPage = new ListPage(this, container, Report.LOST);
        chatsPage = inflater.inflate(R.layout.page_chats, container, false);
        mePage = inflater.inflate(R.layout.page_me, container, false);
        pages = new View[] {homePage, foundPage.view, lostPage.view, chatsPage, mePage};
        for (View p : pages) container.addView(p);

        setupNav();
        setupHome();
        setupChats();
        setupMe();

        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt(EXTRA_TAB, TAB_HOME);
            foundPage.restore(savedInstanceState, "found");
            lostPage.restore(savedInstanceState, "lost");
            legacyAsked = savedInstanceState.getBoolean("legacyAsked");
        } else {
            tab = getIntent().getIntExtra(EXTRA_TAB, TAB_HOME);
        }
        selectTab(tab);
        // 처음 설치해 열었으면 로그인 창을 한 번 보여 줍니다. 로그인 없이 시작해도 됩니다.
        if (savedInstanceState == null && repo.takeFirstRunLogin()) LoginActivity.openFirst(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra(EXTRA_TAB)) selectTab(intent.getIntExtra(EXTRA_TAB, TAB_HOME));
    }

    @Override
    protected void onStart() {
        super.onStart();
        repo.addListener(this);
        repo.start();
        render();
    }

    @Override
    protected void onStop() {
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(EXTRA_TAB, tab);
        outState.putBoolean("legacyAsked", legacyAsked);
        foundPage.save(outState, "found");
        lostPage.save(outState, "lost");
    }

    @Override
    public void onRepoChanged() {
        render();
    }

    private void render() {
        renderHome();
        foundPage.refresh();
        lostPage.refresh();
        renderChats();
        renderMe();
        navItems[TAB_CHATS].findViewById(R.id.nav_dot)
                .setVisibility(repo.unreadChats() > 0 ? View.VISIBLE : View.GONE);
        askLegacy();
    }

    // ---- 탭 ----

    private void setupNav() {
        LinearLayout nav = findViewById(R.id.bottom_nav);
        for (int i = 0; i < 5; i++) {
            View item = getLayoutInflater().inflate(R.layout.item_nav, nav, false);
            ((ImageView) item.findViewById(R.id.nav_icon)).setImageResource(NAV_ICONS[i]);
            ((TextView) item.findViewById(R.id.nav_label)).setText(NAV_LABELS[i]);
            final int index = i;
            item.setOnClickListener(v -> selectTab(index));
            nav.addView(item);
            navItems[i] = item;
        }
    }

    void selectTab(int index) {
        tab = index;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
            boolean on = i == index;
            int color = getColor(on ? R.color.accent : R.color.text3);
            ((ImageView) navItems[i].findViewById(R.id.nav_icon)).setImageTintList(ColorStateList.valueOf(color));
            TextView label = navItems[i].findViewById(R.id.nav_label);
            label.setTextColor(color);
            navItems[i].setSelected(on);
            navItems[i].setContentDescription(getString(NAV_LABELS[i]) + (on ? ", 선택됨" : ""));
        }
        switch (index) {
            case TAB_FOUND:
                Ui.appBar(this, getString(R.string.title_found), null);
                Ui.appBarIcon(this, R.drawable.ic_search, getString(R.string.search), foundPage::toggleSearch);
                Ui.appBarAction(this, "등록", () -> openForm(Report.FOUND));
                break;
            case TAB_LOST:
                Ui.appBar(this, getString(R.string.title_lost), null);
                Ui.appBarIcon(this, R.drawable.ic_search, getString(R.string.search), lostPage::toggleSearch);
                Ui.appBarAction(this, "신고", () -> openForm(Report.LOST));
                break;
            case TAB_CHATS:
                Ui.appBar(this, "채팅", null);
                Ui.appBarIcon(this, 0, null, null);
                Ui.appBarAction(this, null, null);
                break;
            case TAB_ME:
                Ui.appBar(this, getString(R.string.nav_me), null);
                Ui.appBarIcon(this, 0, null, null);
                Ui.appBarAction(this, null, null);
                break;
            default:
                Ui.appBar(this, getString(R.string.app_title), null);
                Ui.appBarIcon(this, 0, null, null);
                Ui.appBarAction(this, null, null);
        }
        updateBackHandling();
    }

    /** 홈이 아닌 탭에서 뒤로 가기를 누르면 홈으로 돌아갑니다. */
    private void updateBackHandling() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (tab != TAB_HOME && backCallback == null) {
            OnBackInvokedCallback cb = () -> selectTab(TAB_HOME);
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        } else if (tab == TAB_HOME && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (tab != TAB_HOME) selectTab(TAB_HOME);
        else super.onBackPressed();
    }

    // ---- 홈 ----

    private void setupHome() {
        menu(R.id.menu_found, R.drawable.ic_box, R.color.menu_amber, R.string.menu_found, v -> selectTab(TAB_FOUND));
        menu(R.id.menu_lost, R.drawable.ic_search, R.color.menu_green, R.string.menu_lost, v -> selectTab(TAB_LOST));
        menu(R.id.menu_report, R.drawable.ic_megaphone, R.color.menu_red, R.string.menu_report, v -> openForm(Report.LOST));
        menu(R.id.menu_register, R.drawable.ic_add_box, R.color.menu_blue, R.string.menu_register, v -> openForm(Report.FOUND));
        setMenuSub(R.id.menu_report, getString(R.string.menu_report_sub));
        setMenuSub(R.id.menu_register, getString(R.string.menu_register_sub));
    }

    private void menu(int id, int icon, int color, int title, View.OnClickListener click) {
        View m = homePage.findViewById(id);
        ImageView iv = m.findViewById(R.id.menu_icon);
        iv.setImageResource(icon);
        iv.setImageTintList(ColorStateList.valueOf(getColor(color)));
        ((TextView) m.findViewById(R.id.menu_title)).setText(title);
        m.setOnClickListener(click);
    }

    private void setMenuSub(int id, String text) {
        ((TextView) homePage.findViewById(id).findViewById(R.id.menu_sub)).setText(text);
    }

    private void renderHome() {
        boolean loaded = repo.itemsLoaded();
        setMenuSub(R.id.menu_found, loaded
                ? "주인을 기다리는 습득물 " + repo.count(Report.FOUND, false) + "건" : "주인을 기다리는 습득물");
        setMenuSub(R.id.menu_lost, loaded
                ? "친구가 찾고 있는 분실물 " + repo.count(Report.LOST, false) + "건" : "친구가 찾고 있는 분실물");

        LinearLayout recent = homePage.findViewById(R.id.recent_list);
        recent.removeAllViews();
        if (repo.problem() != null) {
            Ui.addEmptyRow(recent, repo.problem());
            return;
        }
        if (!loaded) {
            Ui.addEmptyRow(recent, "불러오는 중…");
            return;
        }
        List<Report> items = repo.items();
        if (items.isEmpty()) {
            Ui.addEmptyRow(recent, getString(R.string.recent_empty));
            return;
        }
        for (int i = 0; i < Math.min(3, items.size()); i++) {
            if (i > 0) Ui.addDivider(recent);
            Report r = items.get(i);
            View row = Ui.reportRow(getLayoutInflater(), recent, r);
            row.setOnClickListener(v -> openDetail(r.id));
            recent.addView(row);
        }
    }

    // ---- 채팅 ----

    private void setupChats() {
        ListView list = chatsPage.findViewById(R.id.chat_list);
        list.setAdapter(chatAdapter);
        list.setEmptyView(chatsPage.findViewById(R.id.chat_empty));
        list.setOnItemClickListener((p, v, position, id) -> startActivity(
                new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CHAT, chatAdapter.getItem(position).id)));
    }

    private void renderChats() {
        chatAdapter.set(repo.chats());
    }

    private final class ChatAdapter extends BaseAdapter {
        private List<Chat> items = new ArrayList<>();

        void set(List<Chat> list) {
            items = list;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Chat getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return items.get(position).id.hashCode();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_chat, parent, false);
            Ui.bindChatRow(row, items.get(position), repo.uid());
            return row;
        }
    }

    // ---- 내 정보 ----

    private void setupMe() {
        LinearLayout guide = mePage.findViewById(R.id.guide_container);
        for (String[] section : GUIDE) {
            TextView header = (TextView) getLayoutInflater().inflate(R.layout.item_section_header, guide, false);
            header.setText(section[0]);
            guide.addView(header);
            LinearLayout box = (LinearLayout) getLayoutInflater().inflate(R.layout.item_section, guide, false);
            boolean numbered = section[0].startsWith("물건을");
            for (int i = 1; i < section.length; i++) {
                if (i > 1) Ui.addDivider(box);
                View row = getLayoutInflater().inflate(R.layout.item_step, box, false);
                ((TextView) row.findViewById(R.id.step_no)).setText(numbered ? String.valueOf(i) : "·");
                String text = section[i];
                int q = text.indexOf("? ");
                TextView body = row.findViewById(R.id.step_text);
                if (q > 0) {
                    // 자주 묻는 질문: 질문은 굵게
                    android.text.SpannableStringBuilder s = new android.text.SpannableStringBuilder(text.substring(0, q + 1));
                    s.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, s.length(), 0);
                    s.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.text)), 0, s.length(), 0);
                    s.append('\n').append(text.substring(q + 2));
                    body.setText(s);
                } else {
                    body.setText(text);
                }
                box.addView(row);
            }
            guide.addView(box);
        }
        mePage.findViewById(R.id.row_nickname).setOnClickListener(v -> editNickname());
        mePage.findViewById(R.id.row_account).setOnClickListener(v -> {
            if (repo.accountEmail() == null && repo.googleEmail() == null && !repo.kakaoLinked()) {
                LoginActivity.open(this, LoginActivity.LOGIN);
            }
        });
        mePage.findViewById(R.id.row_homepage).setOnClickListener(v -> Ui.openUrl(this, Ui.HOMEPAGE));
        mePage.findViewById(R.id.row_admin).setOnClickListener(v -> Ui.openUrl(this, Repo.ADMIN_URL));
        ((TextView) mePage.findViewById(R.id.version_value)).setText(versionName());
    }

    private void renderMe() {
        ((TextView) mePage.findViewById(R.id.nickname_value)).setText(repo.nickname());
        // 이용 제한 안내와 관리자 메뉴
        TextView ban = mePage.findViewById(R.id.ban_note);
        String reason = repo.bannedReason();
        ban.setVisibility(reason.isEmpty() ? View.GONE : View.VISIBLE);
        if (!reason.isEmpty()) {
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder("이용이 제한된 계정이에요");
            b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), 0);
            b.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.danger)), 0, b.length(), 0);
            b.append('\n').append("글을 올리거나 채팅할 수 없어요. 사유: ").append(reason);
            ban.setText(b);
        }
        boolean admin = repo.isAdmin();
        mePage.findViewById(R.id.row_admin).setVisibility(admin ? View.VISIBLE : View.GONE);
        mePage.findViewById(R.id.divider_admin).setVisibility(admin ? View.VISIBLE : View.GONE);
        String google = repo.googleEmail();
        String email = repo.accountEmail();
        renderAccountActions(email, google);
        TextView value = mePage.findViewById(R.id.account_value);
        TextView note = mePage.findViewById(R.id.account_note);
        value.setTextColor(getColor(R.color.text2));
        if (email != null) {
            boolean ok = repo.emailVerified();
            value.setText(ok ? email : email + " · 인증 필요");
            if (!ok) value.setTextColor(getColor(R.color.danger));
            note.setText(ok
                    ? "이메일 계정으로 로그인되어 있어요. 다른 휴대폰이나 웹에서 같은 이메일로 로그인하면 글과 대화를 이어서 볼 수 있어요. 다른 사람에게는 이메일이 아니라 닉네임만 보여요."
                    : "메일함에서 '이메일을 인증하세요' 메일의 링크를 눌러 인증을 마쳐 주세요. 인증해야 다른 기기에서 이 계정으로 로그인할 수 있어요. 메일이 없으면 스팸함도 확인해 주세요.");
        } else if (google != null || repo.kakaoLinked()) {
            value.setText(google != null ? google : "카카오 계정");
            note.setText((google != null ? "Google" : "카카오") + " 계정으로 로그인되어 있어요. 다른 휴대폰이나 웹에서 같은 계정으로 로그인하면 글과 대화를 이어서 볼 수 있어요. 다른 사람에게는 이메일이 아니라 닉네임만 보여요.");
        } else {
            value.setText("로그인·회원가입");
            value.setTextColor(getColor(R.color.accent));
            note.setText("로그인 없이 익명 계정으로 쓰고 있어요. 이메일로 가입하거나 Google·카카오로 로그인해 두면 앱을 지우거나 다른 기기·웹에서도 지금 글과 대화를 이어서 볼 수 있어요. 가입은 선택이에요.");
        }
        LinearLayout mine = mePage.findViewById(R.id.my_items);
        mine.removeAllViews();
        String me = repo.uid();
        int n = 0;
        for (Report r : repo.items()) {
            if (!r.isMine(me)) continue;
            if (n > 0) Ui.addDivider(mine);
            View row = Ui.reportRow(getLayoutInflater(), mine, r);
            row.setOnClickListener(v -> openDetail(r.id));
            mine.addView(row);
            n++;
        }
        if (n == 0) Ui.addEmptyRow(mine, repo.itemsLoaded() ? "아직 올린 물건이 없어요." : "불러오는 중…");
    }

    private void editNickname() {
        EditText input = new EditText(this);
        input.setText(repo.nickname());
        input.setSelectAllOnFocus(true);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(12)});
        FrameLayout box = new FrameLayout(this);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("닉네임")
                .setMessage("채팅과 물건 글에 보이는 이름이에요. 실명이나 학번은 쓰지 마세요. (12자까지)")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) Ui.toast(this, "닉네임을 적어 주세요.");
                    else {
                        repo.setNickname(name);
                        Ui.toast(this, "앞으로 올리는 글과 새 대화에 '" + name + "'(으)로 보여요.");
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---- 계정 (선택): 로그인 화면은 LoginActivity ----

    private void renderAccountActions(String email, String google) {
        LinearLayout box = mePage.findViewById(R.id.account_actions);
        box.removeAllViews();
        if (email == null && google == null && !repo.kakaoLinked()) return;
        if (email != null && !repo.emailVerified()) {
            addAction(box, "인증 메일 다시 보내기", false, () -> repo.resendVerification((r, e) ->
                    Ui.toast(this, e != null ? e : email + "로 인증 메일을 보냈어요.")));
            addAction(box, "인증 확인", false, () -> repo.checkVerified((ok, e) -> Ui.toast(this,
                    e != null ? e : ok ? "인증을 마쳤어요." : "아직 인증되지 않았어요. 메일의 링크를 눌러 주세요.")));
        }
        if (email != null) addAction(box, "비밀번호 변경", false, () -> LoginActivity.open(this, LoginActivity.PASSWORD));
        addAction(box, "로그아웃", true, this::askSignOut);
    }

    private void addAction(LinearLayout box, String label, boolean danger, Runnable action) {
        Ui.addDivider(box);
        TextView row = new TextView(this);
        row.setText(label);
        row.setTextSize(15);
        row.setTextColor(getColor(danger ? R.color.danger : R.color.text));
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_row);
        row.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        row.setOnClickListener(v -> action.run());
        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
    }

    private void askSignOut() {
        new AlertDialog.Builder(this)
                .setTitle("로그아웃할까요?")
                .setMessage("로그아웃하면 새 익명 계정으로 바뀌어요. 다시 같은 계정으로 로그인하면 지금 글과 대화가 돌아와요.")
                .setPositiveButton("로그아웃", (d, w) -> {
                    repo.signOut();
                    Ui.toast(this, "로그아웃했어요.");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---- 1.0 데이터 ----

    private void askLegacy() {
        if (legacyAsked || repo.uid() == null) return;
        List<Report> old = repo.legacyReports();
        if (old.isEmpty()) return;
        legacyAsked = true;
        new AlertDialog.Builder(this)
                .setTitle("이전 버전의 신고 " + old.size() + "건")
                .setMessage("1.0에서 이 휴대폰에만 저장해 둔 신고가 있어요. 다른 학생도 볼 수 있게 목록에 올릴까요?")
                .setPositiveButton("올리기", (d, w) -> {
                    repo.uploadLegacy(old);
                    Ui.toast(this, old.size() + "건을 올렸어요.");
                })
                .setNegativeButton("지우기", (d, w) -> repo.clearLegacy())
                .setNeutralButton("나중에", null)
                .show();
    }

    // ---- 이동 ----

    private void openForm(String kind) {
        startActivity(new Intent(this, FormActivity.class).putExtra(FormActivity.EXTRA_KIND, kind));
    }

    private void openDetail(String id) {
        startActivity(new Intent(this, DetailActivity.class).putExtra(DetailActivity.EXTRA_ID, id));
    }

    @SuppressWarnings("deprecation")
    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }
}
