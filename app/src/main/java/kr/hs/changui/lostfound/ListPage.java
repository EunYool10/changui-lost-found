package kr.hs.changui.lostfound;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 습득물 탭 / 분실물 탭: 종류 칩, 검색, 해결된 물건 보기, 사진 목록 */
final class ListPage {
    final View view;
    private final Activity activity;
    private final Repo repo;
    private final String kind;

    private String category = "";
    private boolean showResolved;
    private boolean searchOpen;

    private final View searchBox;
    private final EditText search;
    private final LinearLayout chips;
    private final Switch resolvedSwitch;
    private final TextView count;
    private final TextView empty;
    private final Adapter adapter = new Adapter();

    ListPage(Activity activity, ViewGroup parent, String kind) {
        this.activity = activity;
        this.kind = kind;
        repo = Repo.get(activity);
        view = activity.getLayoutInflater().inflate(R.layout.page_list, parent, false);
        searchBox = view.findViewById(R.id.search_box);
        search = view.findViewById(R.id.search);
        chips = view.findViewById(R.id.chips);
        resolvedSwitch = view.findViewById(R.id.switch_resolved);
        count = view.findViewById(R.id.list_count);
        empty = view.findViewById(R.id.empty);
        ListView list = view.findViewById(R.id.list);

        // 두 탭이 같은 레이아웃을 쓰므로 입력값은 직접 저장합니다.
        search.setSaveEnabled(false);
        resolvedSwitch.setSaveEnabled(false);

        ((TextView) view.findViewById(R.id.resolved_label))
                .setText(Report.LOST.equals(kind) ? "찾은 물건도 보기" : "돌려준 물건도 보기");

        list.setAdapter(adapter);
        list.setEmptyView(empty);
        list.setOnItemClickListener((p, v, position, id) -> activity.startActivity(
                new Intent(activity, DetailActivity.class)
                        .putExtra(DetailActivity.EXTRA_ID, adapter.getItem(position).id)));

        view.findViewById(R.id.row_resolved).setOnClickListener(v -> {
            showResolved = !showResolved;
            resolvedSwitch.setChecked(showResolved);
            refresh();
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                refresh();
            }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                Ui.hideKeyboard(v);
                return true;
            }
            return false;
        });
        buildChips();
    }

    private void buildChips() {
        ColorStateList textColors = activity.getColorStateList(R.color.chip_text);
        List<String> names = new ArrayList<>();
        names.add("");
        for (String c : FormActivity.CATEGORIES) names.add(c);
        for (String name : names) {
            TextView chip = new TextView(activity);
            chip.setText(name.isEmpty() ? activity.getString(R.string.all) : name);
            chip.setTag(name);
            chip.setTextSize(14);
            chip.setTextColor(textColors);
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setGravity(android.view.Gravity.CENTER);
            int h = Ui.dp(activity, 12);
            chip.setPadding(h, 0, h, 0);
            chip.setMinWidth(Ui.dp(activity, 48));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 34));
            p.setMarginEnd(Ui.dp(activity, 6));
            chip.setOnClickListener(v -> {
                category = (String) v.getTag();
                refresh();
                // 고른 칩이 화면 밖이면 보이게 밀어 줍니다.
                android.graphics.Rect rect = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
                v.requestRectangleOnScreen(rect, false);
            });
            chips.addView(chip, p);
        }
    }

    void toggleSearch() {
        searchOpen = !searchOpen;
        searchBox.setVisibility(searchOpen ? View.VISIBLE : View.GONE);
        if (searchOpen) {
            search.requestFocus();
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        } else {
            search.setText("");
            Ui.hideKeyboard(search);
        }
    }

    void save(Bundle out, String key) {
        out.putString(key + "_category", category);
        out.putBoolean(key + "_resolved", showResolved);
        out.putBoolean(key + "_search", searchOpen);
        out.putString(key + "_query", search.getText().toString());
    }

    void restore(Bundle in, String key) {
        category = in.getString(key + "_category", "");
        showResolved = in.getBoolean(key + "_resolved");
        searchOpen = in.getBoolean(key + "_search");
        searchBox.setVisibility(searchOpen ? View.VISIBLE : View.GONE);
        search.setText(in.getString(key + "_query", ""));
    }

    void refresh() {
        resolvedSwitch.setChecked(showResolved);

        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Report> shown = new ArrayList<>();
        java.util.Map<String, Integer> perCategory = new java.util.HashMap<>();
        int total = 0;
        int base = 0;
        for (Report r : repo.items()) {
            if (!kind.equals(r.kind)) continue;
            total++;
            if (!showResolved && r.isResolved()) continue;
            if (!q.isEmpty() && !matches(r, q)) continue;
            // 종류를 고르기 전의 목록: 칩마다 개수를 셉니다.
            base++;
            Integer n = perCategory.get(r.category);
            perCategory.put(r.category, n == null ? 1 : n + 1);
            if (!category.isEmpty() && !category.equals(r.category)) continue;
            shown.add(r);
        }
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView chip = (TextView) chips.getChildAt(i);
            String name = (String) chip.getTag();
            boolean on = category.equals(name);
            Integer n = name.isEmpty() ? Integer.valueOf(base) : perCategory.get(name);
            int count = n == null ? 0 : n;
            chip.setSelected(on);
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            chip.setAlpha(count == 0 && !on ? 0.5f : 1f);
            String label = name.isEmpty() ? activity.getString(R.string.all) : name;
            if (!repo.itemsLoaded()) {
                chip.setText(label);
            } else {
                android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(label + "  " + count);
                int from = label.length() + 2;
                sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), from, sb.length(), 0);
                sb.setSpan(new android.text.style.ForegroundColorSpan(on
                        ? (activity.getColor(R.color.on_accent) & 0x00FFFFFF) | 0xCC000000
                        : activity.getColor(R.color.text3)), from, sb.length(), 0);
                chip.setText(sb);
            }
            chip.setContentDescription(label + " " + count + "건");
        }
        boolean lost = Report.LOST.equals(kind);
        String label = showResolved ? "전체" : (lost ? "찾는 중" : "보관 중");
        count.setText(label + " " + shown.size() + "건");

        if (repo.problem() != null) {
            empty.setText(repo.problem());
        } else if (!repo.itemsLoaded()) {
            empty.setText("불러오는 중…");
        } else if (total == 0) {
            empty.setText(lost ? "아직 등록된 분실물이 없어요.\n오른쪽 위 '신고'로 잃어버린 물건을 알려 주세요."
                    : "아직 등록된 습득물이 없어요.\n물건을 주웠다면 오른쪽 위 '등록'을 눌러 주세요.");
        } else if (!q.isEmpty()) {
            empty.setText("'" + search.getText().toString().trim() + "'에 맞는 물건이 없어요.");
        } else {
            empty.setText("조건에 맞는 물건이 없어요.");
        }
        adapter.set(shown);
    }

    private static boolean matches(Report r, String q) {
        return has(r.name, q) || has(r.place, q) || has(r.detail, q) || has(r.category, q) || has(r.storage, q);
    }

    private static boolean has(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }

    private final class Adapter extends BaseAdapter {
        private List<Report> items = new ArrayList<>();

        void set(List<Report> list) {
            items = list;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Report getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return items.get(position).id.hashCode();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null ? convertView
                    : activity.getLayoutInflater().inflate(R.layout.item_report, parent, false);
            Ui.bindRow(row, items.get(position));
            return row;
        }
    }
}
