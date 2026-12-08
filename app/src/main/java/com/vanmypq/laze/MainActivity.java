package com.vanmypq.laze;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 2, pad, pad);

        TextView title = new TextView(this);
        title.setText("Laze Ghi Chú");
        title.setTextSize(24);
        title.setTextColor(0xFF1F3A5F);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, pad, 0, pad);
        root.addView(status);

        Button b1 = new Button(this);
        b1.setText("1. Mở cài đặt Trợ năng để BẬT dịch vụ");
        b1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        root.addView(b1);

        Button b2 = new Button(this);
        b2.setText("2. Tắt tối ưu pin cho app (để chạy ngầm ổn định)");
        b2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
        root.addView(b2);

        TextView guide = new TextView(this);
        guide.setTextSize(15);
        guide.setPadding(0, pad, 0, 0);
        guide.setText(
            "CÁCH DÙNG\n\n"
          + "• Sau khi bật dịch vụ, có nút tròn ✎ nổi trên mọi màn hình (kéo để di chuyển). Chạm ✎ để mở thanh công cụ.\n\n"
          + "• ⏸ Không bắt chạm (MẶC ĐỊNH khi mở app): dùng điện thoại hoàn toàn bình thường, không trễ (nét vẽ vẫn hiện).\n"
          + "• 👆 Laze: chọn nút này thì chế độ laze được GIỮ NGUYÊN cho tới khi bạn chọn công cụ khác. Đặt ngón tay GIỮ khoảng 0,35 giây ở bất cứ đâu → nút đổi thành 🔴 và hiện chấm laze, kéo ngón tay để chỉ; thả tay → chấm tắt ngay, nút về 👆, vẫn ở chế độ laze cho lần giữ tiếp theo. Chạm nhanh/vuốt vẫn điều khiển ứng dụng bên dưới (vuốt nhanh cuộn/lật trang mạnh hơn); không bấm giữ/zoom hai ngón trong app khác được, cần thì chọn ⏸.\n"
          + "• ✏️ Bút (mặc định nét S), 🖍 Dạ quang: vẽ chú thích lên mọi ứng dụng, cả màn hình chính. Đang viết mà chạm GIỮ yên một chỗ khoảng 0,6 giây thì tạm chuyển sang 🧽 Tẩy (kéo ngón tay để xóa nét); nhấc tay là tự quay lại bút/dạ quang đang dùng.\n"
          + "• Vẽ đường thẳng hoặc hình (tam giác, tứ giác, hình chữ nhật/vuông, đa giác, hình tròn/elip) rồi GIỮ yên ngón tay khoảng nửa giây: nét tự bắt thẳng hoặc nhận dạng thành hình đều (máy rung nhẹ), nhấc tay để chốt.\n• 🧽 Tẩy: chạm vào nét để xóa cả nét.\n"
          + "• ● chọn màu, S/M/L đổi cỡ nét, ↩ hoàn tác, 🗑 xóa hết, 👁 ẩn/hiện nét vẽ.\n"
          + "• Chọn xong công cụ/màu/cỡ nét, thanh công cụ tự thu thành nút ✎ mờ, núp vào cạnh hông gần nhất. Chạm nút ✎ để gọi lại, kéo nút để đổi chỗ (thả ra sẽ tự bám cạnh).\n• ✕ thu gọn và về chế độ ⏸ không bắt chạm (nét vẽ vẫn giữ trên màn hình).\n\n"
          + "Lưu ý Vivo: nếu app bị tắt, vào Cài đặt → Pin → Mức tiêu thụ pin nền → cho phép app, và khóa app trong màn hình đa nhiệm.");
        root.addView(guide);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean on = isServiceOn();
        status.setText(on ? "✅ Dịch vụ ĐÃ BẬT – nút ✎ đang nổi trên màn hình."
                          : "⚠️ Dịch vụ CHƯA BẬT. Nhấn nút 1, chọn \"Laze Ghi Chú\" (có thể nằm trong mục Dịch vụ đã tải xuống) rồi bật.");
        status.setTextColor(on ? 0xFF2E7D32 : 0xFFC62828);
    }

    private boolean isServiceOn() {
        String s = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/" + AnnotateService.class.getName());
    }
}
