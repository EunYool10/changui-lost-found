package kr.hs.changui.lostfound;

import android.app.*;
import android.os.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import org.json.*;

public class MainActivity extends Activity {
  int navy=Color.rgb(23,52,84), teal=Color.rgb(29,140,127), ink=Color.rgb(36,48,62), muted=Color.rgb(111,125,141), bg=Color.rgb(246,248,251);
  LinearLayout root, content; String mode="분실물"; JSONArray reports;
  public void onCreate(Bundle b){super.onCreate(b); getWindow().setStatusBarColor(navy); getWindow().setNavigationBarColor(Color.WHITE);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); reports=load(); showHome();}
  int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
  TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
  LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
  void base(){root=column();root.setBackgroundColor(bg); ScrollView sc=new ScrollView(this);content=column();content.setPadding(dp(20),dp(20),dp(20),dp(28));sc.addView(content);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);}
  void heading(String title,String sub){TextView h=text(title,25,navy);h.setTypeface(null,Typeface.BOLD);content.addView(h);TextView s=text(sub,14,muted);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(7);p.bottomMargin=dp(18);content.addView(s,p);}
  TextView button(String label,int color,Runnable act){TextView v=text(label,15,Color.WHITE);v.setGravity(17);v.setTypeface(null,Typeface.BOLD);v.setPadding(dp(16),dp(14),dp(16),dp(14));v.setBackgroundColor(color);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);content.addView(v,p);v.setOnClickListener(x->act.run());return v;}
  void card(String title,String detail){LinearLayout c=column();c.setPadding(dp(16),dp(14),dp(16),dp(14));c.setBackgroundColor(Color.WHITE);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);content.addView(c,p);TextView t=text(title,16,ink);t.setTypeface(null,Typeface.BOLD);c.addView(t);TextView d=text(detail,14,muted);LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(-1,-2);q.topMargin=dp(7);c.addView(d,q);}
  void showHome(){base();heading("창의경영고 분실물 센터","학교 안에서 잃어버린 물건을 함께 찾아요");card("분실물 신고","잃어버린 장소와 특징을 등록해 주세요.");button("분실물 신고하기",navy,()->showForm("분실물"));card("습득물 등록","주운 물건은 안전하게 보관하고 등록해 주세요.");button("습득물 등록하기",teal,()->showForm("습득물"));button("등록된 물건 보기  ·  "+reports.length(),Color.rgb(75,94,115),()->showList());card("안내","귀중품·전자기기는 담임 선생님 또는 교무실에 맡겨 주세요. 연락처 등 민감한 정보는 등록하지 마세요.");TextView link=text("학교 공식 홈페이지 열기  ↗",14,navy);content.addView(link);link.setOnClickListener(v->{try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://cem-h.goegm.kr/cem-h/main.do")));}catch(Exception e){}});}
  EditText field(String hint){EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setTextSize(15);e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setBackgroundColor(Color.WHITE);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);content.addView(e,p);return e;}
  void showForm(String kind){mode=kind;base();heading(kind+" 등록", "창의경영고 구성원이 확인할 수 있도록 내용을 적어 주세요.");TextView tip=text("물건명",14,ink);content.addView(tip);EditText name=field("예: 검은색 필통");content.addView(text("종류",14,ink));Spinner category=new Spinner(this);String[] cats={"학용품","전자기기","의류·가방","액세서리","도서","기타"};category.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,cats));content.addView(category);content.addView(text("장소",14,ink));EditText place=field("예: 2층 도서실");content.addView(text("날짜",14,ink));EditText date=field("예: 11월 25일");content.addView(text("특징",14,ink));EditText detail=field("색상, 모양 등 공개해도 되는 정보");button("등록하기",teal,()->{if(name.getText().toString().trim().isEmpty()){name.setError("물건명을 입력해 주세요");return;}JSONObject o=new JSONObject();try{o.put("kind",kind);o.put("name",name.getText().toString().trim());o.put("category",category.getSelectedItem().toString());o.put("place",place.getText().toString().trim());o.put("date",date.getText().toString().trim());o.put("detail",detail.getText().toString().trim());o.put("status","확인 중");reports.put(o);save();new AlertDialog.Builder(this).setMessage("이 기기에 신고 내용을 저장했어요. 실제 학교 담당자에게 자동 전송되지는 않습니다.").setPositiveButton("확인",(d,w)->showHome()).show();}catch(Exception e){}});button("취소",muted,()->showHome());}
  void showList(){base();heading("등록된 물건","이 기기에 저장된 신고 목록입니다.");if(reports.length()==0)card("아직 등록된 물건이 없어요","분실물 또는 습득물을 먼저 등록해 주세요.");for(int i=reports.length()-1;i>=0;i--){JSONObject o=reports.optJSONObject(i);if(o!=null)card(o.optString("kind")+" · "+o.optString("name"),o.optString("category")+"  |  "+o.optString("place")+"  |  "+o.optString("date")+"\n"+o.optString("detail")+"\n상태: "+o.optString("status"));}button("처음으로",navy,()->showHome());}
  JSONArray load(){try{return new JSONArray(getPreferences(0).getString("reports","[]"));}catch(Exception e){return new JSONArray();}}
  void save(){getPreferences(0).edit().putString("reports",reports.toString()).apply();}
}
