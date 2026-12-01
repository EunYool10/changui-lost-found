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

    /** 이용 방법: 상황을 고르면 그때 따라 할 단계가 보입니다. 단계는 {제목, 설명} */
    static final String[] GUIDE_TABS = {"잃어버렸어요", "주웠어요", "채팅 규칙"};
    static final String[][][] GUIDE_STEPS = {
            {
                    {"습득물부터 찾아보기", "'습득물' 탭에서 누가 이미 주워 올렸는지 확인해요. 위쪽 종류 버튼이나 검색으로 좁힐 수 있어요."},
                    {"분실물 신고하기", "없으면 홈의 '분실물 신고'에서 물건 이름, 종류, 잃어버린 장소와 날짜를 적어요. 비슷한 사진이 있으면 함께 올려요."},
                    {"비슷한 물건 확인하기", "내 글 아래 '비슷한 습득물'에 비슷한 물건이 올라오면 보여요. 가끔 확인해 주세요."},
                    {"채팅으로 약속 잡기", "내 물건 같으면 '제 물건이에요 · 채팅'을 눌러 주운 사람과 이야기하고, 채팅방 메뉴의 '약속 잡기'로 만날 곳과 시간을 정해요."},
                    {"찾았다고 표시하기", "돌려받았으면 내 글에서 '찾았어요'를 눌러 주세요. 다른 친구들이 헷갈리지 않아요."}},
            {
                    {"귀중품은 먼저 맡기기", "지갑, 휴대폰 같은 귀중품은 담임 선생님이나 교무실에 먼저 맡겨요."},
                    {"습득물 등록하기", "홈의 '습득물 등록'에서 사진을 찍고, 주운 장소와 맡겨 둔 곳을 적어요."},
                    {"채팅 확인하기", "주인이 채팅을 보내면 아래 '채팅' 탭에 빨간 점이 생겨요. 돌려줄 장소와 시간을 정해요."},
                    {"돌려줬다고 표시하기", "글이나 채팅방 메뉴에서 '주인에게 돌려줬어요'를 눌러 주세요."}},
            {
                    {"개인정보는 보내지 않기", "전화번호, 주소, 학번은 채팅으로 보내지 마세요."},
                    {"사람 많은 곳에서 만나기", "교무실 앞처럼 학교 안에서 사람이 많은 곳에서 만나요."},
                    {"불쾌하면 신고·차단", "채팅방 오른쪽 위 메뉴에서 신고하거나 차단할 수 있어요."},
                    {"운영자가 대화를 확인해요", "괴롭힘이나 사기를 막기 위해 운영자가 모든 대화를 볼 수 있어요. 욕설이나 부적절한 말은 운영자가 가리거나 지울 수 있고, 원래 내용은 운영자만 보는 보관함에 남아요."}},
    };
    static final String[][] FAQ = {
            {"로그인해야 하나요?", "아니요. 앱을 열면 익명 계정이 자동으로 만들어져서 바로 쓸 수 있어요. 원하면 아래 '계정'에서 이메일로 가입하거나 Google·카카오로 로그인할 수 있어요."},
            {"운영자가 채팅을 볼 수 있나요?", "네. 괴롭힘이나 사기를 막기 위해 운영자는 모든 대화를 읽을 수 있어요. 욕설이나 부적절한 말은 가리거나 지울 수 있고, 대화에 메시지를 보내지는 않아요. 운영자가 가리거나 지운 메시지, 신고된 사진과 글은 운영자만 보는 보관함에 남아요."},
            {"대화 목록을 한 번에 정리할 수 있나요?", "네. '채팅' 탭 오른쪽 위 '정리'를 누르고 나갈 대화를 고른 뒤 '나가기'를 누르면 돼요. '모두 선택'도 있어요."},
            {"닉네임은 어떻게 바꾸나요?", "아래 '내 정보'에서 바꿀 수 있어요. 실명이나 학번은 쓰지 마세요."},
            {"앱을 지우면 어떻게 되나요?", "가입하지 않았다면 익명 계정과 대화 목록이 사라져요. 이메일·Google·카카오로 로그인해 두면 다시 로그인해서 이어서 쓸 수 있어요."},
            {"비밀번호를 잊었다면요?", "아래 '계정'을 눌러 로그인 화면의 '비밀번호 찾기'에서 재설정 메일을 받을 수 있어요. 로그인한 뒤에는 '비밀번호 변경'으로 바꿀 수 있어요."},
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
    private LinearLayout guideSteps;
    private final TextView[] guideSegs = new TextView[3];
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
        findViewById(R.id.notice_bar).setOnClickListener(v -> showNotice());
        // 처음 설치해 열었으면 로그인 창을 한 번 보여 줍니다. 로그인 없이 시작해도 됩니다.
        if (savedInstanceState == null && repo.takeFirstRunLogin()) LoginActivity.openFirst(this);
        else if (savedInstanceState == null && !openFromNotification(getIntent())) checkUpdate();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra(EXTRA_TAB)) selectTab(intent.getIntExtra(EXTRA_TAB, TAB_HOME));
        openFromNotification(intent);
    }

    /** 알림을 눌러 들어왔으면 그 대화방·글·문의를 엽니다. */
    private boolean openFromNotification(Intent intent) {
        String type = intent.getStringExtra(PushService.EXTRA_TYPE);
        if (type == null) return false;
        String chatId = intent.getStringExtra(PushService.EXTRA_CHAT_ID);
        String itemId = intent.getStringExtra(PushService.EXTRA_ITEM_ID);
        // 같은 알림을 화면을 돌릴 때 다시 열지 않게 지웁니다.
        intent.removeExtra(PushService.EXTRA_TYPE);
        if ("chat".equals(type) && chatId != null && !chatId.isEmpty()) {
            selectTab(TAB_CHATS);
            startActivity(new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CHAT, chatId));
        } else if ("item".equals(type) && itemId != null && !itemId.isEmpty()) {
            openDetail(itemId);
        } else if ("inquiry".equals(type)) {
            selectTab(TAB_ME);
            startActivity(new Intent(this, InquiryActivity.class));
        } else {
            return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Push.onResult(this, requestCode, grantResults);
        renderMe();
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
        if (repo.expelled()) {
            ExpelledActivity.show(this);
            return;
        }
        renderNotice();
        renderHome();
        foundPage.refresh();
        lostPage.refresh();
        renderChats();
        renderMe();
        navItems[TAB_CHATS].findViewById(R.id.nav_dot)
                .setVisibility(repo.unreadChats() > 0 ? View.VISIBLE : View.GONE);
        askLegacy();
        showNewWarning();
    }

    /** 운영자가 새로 보낸 경고가 있으면 한 번 보여 줍니다. */
    private void showNewWarning() {
        if (isFinishing()) return;
        Object[] w = repo.takeNewWarning();
        if (w == null) return;
        new AlertDialog.Builder(this)
                .setTitle("운영자 경고를 받았어요")
                .setMessage("사유: " + w[0] + "\n\n같은 일이 되풀이되면 글쓰기와 채팅이 1일이나 7일 동안 막히거나 영구 추방될 수 있어요. "
                        + "자세한 기준은 '이용 방법' › '운영 정책'에서 볼 수 있어요.")
                .setPositiveButton("확인", null)
                .show();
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
                Ui.appBarAction(this, "정리", this::cleanupChats);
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

    // ---- 공지 ----

    /** 읽지 않은 공지가 있으면 위쪽에 '새 공지가 있어요'를 보여 줍니다. */
    private void renderNotice() {
        boolean show = repo.hasNewNotice();
        findViewById(R.id.notice_bar).setVisibility(show ? View.VISIBLE : View.GONE);
        findViewById(R.id.notice_divider).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** 공지 전체를 창으로 보여 주고 읽음으로 표시합니다. */
    private void showNotice() {
        String text = repo.notice();
        if (text.isEmpty() || isFinishing()) return;
        long at = repo.noticeAt();
        new AlertDialog.Builder(this)
                .setTitle("공지")
                .setMessage(at > 0 ? text + "\n\n" + Dates.brief(at) + " 올림" : text)
                .setPositiveButton("확인", null)
                .show();
        repo.markNoticeSeen();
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

    /** 올린 지 30일이 지났는데 아직 찾는 중/보관 중인 내 글이 있으면 정리를 권합니다. */
    private void renderOldCard() {
        View card = homePage.findViewById(R.id.old_card);
        Report r = repo.oldOwnItem();
        card.setVisibility(r == null ? View.GONE : View.VISIBLE);
        if (r == null) return;
        long days = (System.currentTimeMillis() - r.createdAt) / 86_400_000L;
        ((TextView) homePage.findViewById(R.id.old_title)).setText("'" + r.name + "' 글을 올린 지 " + days + "일이 지났어요.");
        ((TextView) homePage.findViewById(R.id.old_sub)).setText(r.isLost()
                ? "물건을 찾았나요? 찾았으면 표시해 주세요."
                : "주인에게 돌려줬나요? 돌려줬으면 표시해 주세요.");
        android.widget.Button done = homePage.findViewById(R.id.old_done);
        done.setText(r.isLost() ? "찾았어요" : "돌려줬어요");
        done.setOnClickListener(v -> {
            repo.setResolved(r, true);
            Ui.toast(this, r.isLost() ? "찾음으로 표시했어요." : "돌려줌으로 표시했어요.");
        });
        homePage.findViewById(R.id.old_later).setOnClickListener(v -> {
            repo.snoozeOld(r);
            Ui.toast(this, "2주 뒤에 다시 물어볼게요.");
        });
        card.setOnClickListener(v -> openDetail(r.id));
    }

    private void renderHome() {
        renderOldCard();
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

    /** 대화 정리: 여러 대화를 골라 한 번에 나갑니다. */
    private void cleanupChats() {
        List<Chat> list = new ArrayList<>(repo.chats());
        if (list.isEmpty()) {
            Ui.toast(this, "정리할 대화가 없어요.");
            return;
        }
        String me = repo.uid();
        String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).otherName(me) + " · " + list.get(i).itemName;
        boolean[] picked = new boolean[labels.length];
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("나갈 대화를 고르세요")
                .setMultiChoiceItems(labels, picked, (d, which, on) -> picked[which] = on)
                .setPositiveButton("나가기", null)
                .setNeutralButton("모두 선택", null)
                .setNegativeButton("취소", null)
                .create();
        dialog.setOnShowListener(x -> {
            android.widget.Button all = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            all.setOnClickListener(v -> {
                boolean every = true;
                for (boolean p : picked) every &= p;
                for (int i = 0; i < picked.length; i++) {
                    picked[i] = !every;
                    dialog.getListView().setItemChecked(i, !every);
                }
                all.setText(every ? "모두 선택" : "모두 풀기");
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                List<Chat> chosen = new ArrayList<>();
                for (int i = 0; i < picked.length; i++) if (picked[i]) chosen.add(list.get(i));
                if (chosen.isEmpty()) {
                    Ui.toast(this, "나갈 대화를 먼저 골라 주세요.");
                    return;
                }
                dialog.dismiss();
                new AlertDialog.Builder(this)
                        .setTitle("대화 " + chosen.size() + "개에서 나갈까요?")
                        .setMessage("내 대화 목록에서 사라지고, 상대도 그 대화에 더 이상 메시지를 보낼 수 없어요.")
                        .setPositiveButton("나가기", (d, w) -> repo.leaveAll(chosen, (ok, err) ->
                                Ui.toast(this, Boolean.TRUE.equals(ok) ? "대화 " + chosen.size() + "개에서 나갔어요." : err)))
                        .setNegativeButton("취소", null)
                        .show();
            });
        });
        dialog.show();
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

    /** 이용 방법에서 상황(잃어버렸어요/주웠어요/채팅 규칙)을 고르면 그 단계를 보여 줍니다. */
    private void selectGuide(int index) {
        if (index < 0 || index >= GUIDE_STEPS.length) index = 0;
        getSharedPreferences("lost_found", MODE_PRIVATE).edit().putInt("guide_tab", index).apply();
        for (int i = 0; i < guideSegs.length; i++) {
            boolean on = i == index;
            guideSegs[i].setSelected(on);
            guideSegs[i].setBackgroundResource(on ? R.drawable.bg_seg_on : 0);
            guideSegs[i].setTextColor(getColor(on ? R.color.accent : R.color.text2));
        }
        guideSteps.removeAllViews();
        String[][] steps = GUIDE_STEPS[index];
        for (int i = 0; i < steps.length; i++) {
            View row = getLayoutInflater().inflate(R.layout.item_guide_step, guideSteps, false);
            ((TextView) row.findViewById(R.id.step_no)).setText(String.valueOf(i + 1));
            ((TextView) row.findViewById(R.id.step_title)).setText(steps[i][0]);
            ((TextView) row.findViewById(R.id.step_desc)).setText(steps[i][1]);
            row.findViewById(R.id.step_line).setVisibility(i == steps.length - 1 ? View.INVISIBLE : View.VISIBLE);
            guideSteps.addView(row);
        }
    }

    private void setupMe() {
        LinearLayout guide = mePage.findViewById(R.id.guide_container);
        View top = getLayoutInflater().inflate(R.layout.view_guide, guide, false);
        guide.addView(top);
        guideSteps = top.findViewById(R.id.guide_steps);
        int[] segIds = {R.id.guide_seg0, R.id.guide_seg1, R.id.guide_seg2};
        for (int i = 0; i < segIds.length; i++) {
            final int index = i;
            guideSegs[i] = top.findViewById(segIds[i]);
            guideSegs[i].setText(GUIDE_TABS[i]);
            guideSegs[i].setOnClickListener(v -> selectGuide(index));
        }
        selectGuide(getSharedPreferences("lost_found", MODE_PRIVATE).getInt("guide_tab", 0));

        TextView faqHeader = (TextView) getLayoutInflater().inflate(R.layout.item_section_header, guide, false);
        faqHeader.setText("자주 묻는 질문");
        guide.addView(faqHeader);
        LinearLayout faqBox = (LinearLayout) getLayoutInflater().inflate(R.layout.item_section, guide, false);
        for (int i = 0; i < FAQ.length; i++) {
            if (i > 0) Ui.addDivider(faqBox);
            View row = getLayoutInflater().inflate(R.layout.item_faq, faqBox, false);
            ((TextView) row.findViewById(R.id.faq_q)).setText(FAQ[i][0]);
            TextView answer = row.findViewById(R.id.faq_a);
            answer.setText(FAQ[i][1]);
            ImageView chev = row.findViewById(R.id.faq_chev);
            row.findViewById(R.id.faq_head).setOnClickListener(v -> {
                boolean open = answer.getVisibility() != View.VISIBLE;
                answer.setVisibility(open ? View.VISIBLE : View.GONE);
                chev.setRotation(open ? 180 : 0);
            });
            faqBox.addView(row);
        }
        guide.addView(faqBox);
        mePage.findViewById(R.id.row_nickname).setOnClickListener(v -> editNickname());
        mePage.findViewById(R.id.row_account).setOnClickListener(v -> {
            if (repo.accountEmail() == null && repo.googleEmail() == null && !repo.kakaoLinked()) {
                LoginActivity.open(this, LoginActivity.LOGIN);
            }
        });
        mePage.findViewById(R.id.row_homepage).setOnClickListener(v -> Ui.openUrl(this, Ui.HOMEPAGE));
        mePage.findViewById(R.id.row_terms).setOnClickListener(v -> Legal.show(this, Legal.TERMS));
        mePage.findViewById(R.id.row_privacy).setOnClickListener(v -> Legal.show(this, Legal.PRIVACY));
        mePage.findViewById(R.id.row_policy).setOnClickListener(v -> Legal.show(this, Legal.POLICY));
        mePage.findViewById(R.id.row_admin).setOnClickListener(v -> Ui.openUrl(this, Repo.ADMIN_URL));
        mePage.findViewById(R.id.row_notify).setOnClickListener(v -> Push.toggle(this));
        mePage.findViewById(R.id.row_notice).setOnClickListener(v -> showNotice());
        mePage.findViewById(R.id.row_inquiry).setOnClickListener(v -> startActivity(new Intent(this, InquiryActivity.class)));
        mePage.findViewById(R.id.row_delete_account).setOnClickListener(v -> askDeleteAccount());
        ((TextView) mePage.findViewById(R.id.version_value)).setText(versionName());
    }

    /** 알림을 켜거나 끈 뒤 (Push에서 부름) */
    void onPushChanged() {
        renderMe();
    }

    private void renderMe() {
        ((TextView) mePage.findViewById(R.id.nickname_value)).setText(repo.nickname());
        // 알림: 스위치와 지금 상태
        boolean pushOn = repo.pushEnabled();
        boolean systemOff = pushOn && Push.systemOff(this);
        ((android.widget.Switch) mePage.findViewById(R.id.notify_switch)).setChecked(pushOn && !systemOff);
        ((TextView) mePage.findViewById(R.id.notify_sub)).setText(systemOff
                ? "휴대폰 설정에서 이 앱 알림이 꺼져 있어요. 눌러서 켜 주세요."
                : "새 메시지, 비슷한 물건, 문의 답변을 알려 줘요");
        mePage.findViewById(R.id.row_notify).setContentDescription("새 메시지 알림, " + Push.status(this));
        boolean notice = !repo.notice().isEmpty();
        mePage.findViewById(R.id.row_notice).setVisibility(notice ? View.VISIBLE : View.GONE);
        mePage.findViewById(R.id.divider_notice).setVisibility(notice ? View.VISIBLE : View.GONE);
        ((TextView) mePage.findViewById(R.id.notice_sub)).setText(repo.notice().replaceAll("\\s+", " ").trim());
        TextView noticeValue = mePage.findViewById(R.id.notice_value);
        noticeValue.setText(repo.hasNewNotice() ? "새 공지" : repo.noticeAt() > 0 ? Dates.brief(repo.noticeAt()) : "");
        noticeValue.setTextColor(getColor(repo.hasNewNotice() ? R.color.accent : R.color.text3));
        // 이용 제한 안내와 관리자 메뉴
        TextView ban = mePage.findViewById(R.id.ban_note);
        String reason = repo.bannedReason();
        Object[] warn = reason.isEmpty() ? repo.recentWarning() : null;
        ban.setVisibility(reason.isEmpty() && warn == null ? View.GONE : View.VISIBLE);
        if (!reason.isEmpty() || warn != null) {
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(!reason.isEmpty() ? "이용이 제한된 계정이에요" : "운영자 경고를 받았어요");
            b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), 0);
            b.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.danger)), 0, b.length(), 0);
            if (!reason.isEmpty()) {
                long until = repo.bannedUntil();
                b.append('\n').append(until > 0 ? Repo.whenText(until) + "까지 " : "").append("글을 올리거나 채팅할 수 없어요. 사유: ").append(reason);
            } else {
                b.append('\n').append(Dates.brief((long) warn[1])).append(" · 사유: ").append(String.valueOf(warn[0]))
                        .append(". 같은 일이 되풀이되면 이용이 제한될 수 있어요.");
            }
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
                    else if (Repo.isBadName(name)) Ui.toast(this, Repo.BAD_NAME_MSG);
                    else if (!repo.isAdmin() && Repo.isReservedName(name)) Ui.toast(this, Repo.RESERVED_NAME_MSG);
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

    private boolean deleting;

    /** 계정 삭제: 서버가 글·사진·보낸 메시지·문의와 계정을 지웁니다. */
    private void askDeleteAccount() {
        if (deleting) {
            Ui.toast(this, "삭제하는 중이에요. 잠시만 기다려 주세요.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("계정을 삭제할까요?")
                .setMessage("올린 글과 사진, 보낸 메시지, 문의가 모두 지워지고 되돌릴 수 없어요. 대화방에는 '탈퇴한 사용자'로 남아요. 삭제한 뒤에는 새 익명 계정으로 바뀌어요.")
                .setPositiveButton("삭제", (d, w) -> {
                    deleting = true;
                    Ui.toast(this, "삭제하는 중이에요. 처음에는 30초쯤 걸릴 수 있어요.");
                    repo.deleteAccount((ok, e) -> {
                        deleting = false;
                        Ui.toast(this, Boolean.TRUE.equals(ok) ? "계정을 삭제했어요." : e);
                        if (Boolean.TRUE.equals(ok)) selectTab(TAB_HOME);
                    });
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
                    Ui.toast(this, old.size() > 1
                            ? "1건을 올렸어요. 나머지는 다음에 앱을 열 때 하나씩 올릴 수 있어요."
                            : "올렸어요.");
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
    static final String SITE_URL = "https://eunyool10.github.io/changui-lost-found/";

    /** 설치 사이트의 version.json을 보고 새 버전이 있으면 알려 줍니다. */
    private void checkUpdate() {
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(SITE_URL + "version.json").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader in = new java.io.BufferedReader(
                        new java.io.InputStreamReader(c.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) sb.append(line);
                }
                org.json.JSONObject a = new org.json.JSONObject(sb.toString()).getJSONObject("android");
                long latest = a.getLong("versionCode");
                String name = a.optString("versionName");
                String apk = a.optString("apk");
                android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
                @SuppressWarnings("deprecation")
                long mine = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                if (latest > mine && !apk.isEmpty()) runOnUiThread(() -> showUpdate(name, apk));
            } catch (Exception ignored) {
                // 인터넷이 없으면 다음에 다시 확인합니다.
            }
        }).start();
    }

    private void showUpdate(String name, String apk) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle("새 버전이 있어요")
                .setMessage("분실물 센터 " + name + "이 나왔어요. 새 버전을 받아 설치해야 글 올리기와 채팅이 제대로 돼요. 지금 쓰던 글과 대화는 그대로 남아요.")
                .setPositiveButton("받기", (d, w) -> Ui.openUrl(this, SITE_URL + apk))
                .setNegativeButton("나중에", null)
                .show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }
}
