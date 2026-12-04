package cc.huoyan.sample.common;

import java.util.LinkedHashMap;
import java.util.Map;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;

/**
 * 本机显示语言与旧业务值分开：底层诊断、餐次和硬件协议不因切换语言而改写。
 */
public final class AppText {
    private static final Map<String, Integer> MESSAGES = messages();
    private static final String[] DIAGNOSTIC_PREFIXES = {
            "识别编码 ", "模型下载 ", "今日已留样 ", "原生相机打开失败（",
            "原生相机打开失败：", "原生相机采集失败：", "原生相机会话创建失败：",
            "原生相机图像读取失败：", "USB 相机打开失败：", "顶尖秤连接失败：",
            "设备串口连接失败：", "电子秤连接中断："
    };
    private static final String[] DIAGNOSTIC_SUFFIXES = {
            "，请在 SDK 连接页检查激活和模型", "，菜名读取失败，请手工确认", " 尚无对应菜名，请手工确认"
    };

    private AppText() {
    }

    public static String text(int resource, Object... arguments) {
        return LocalePreference.wrap(SampleApplication.getInstance()).getString(resource, arguments);
    }

    public static String diagnostic(String original) {
        if (original == null) return "";
        if (!"en".equals(LocalePreference.locale(SampleApplication.getInstance()).getLanguage()))
            return original;
        String translated = diagnosticMessage(original);
        // 外部 SDK 的原始诊断用于排错，保留其内容，不凭字符串猜测业务成功或失败。
        String detailsPrefix = text(R.string.sample_core_external_details, "");
        return containsChinese(translated) && !translated.startsWith(detailsPrefix)
                ? text(R.string.sample_core_external_details, translated) : translated;
    }

    private static String diagnosticMessage(String original) {
        Integer resource = MESSAGES.get(original);
        if (resource != null) return text(resource);
        // 只解析本地约定的完整诊断及边界，避免改写远端原文中同名的菜品或人员。
        for (String key : DIAGNOSTIC_PREFIXES)
            if (original.startsWith(key)) {
                String prefix = text(MESSAGES.get(key));
                String detail = original.substring(key.length());
                if (prefix.endsWith(":")) prefix += " ";
                if (key.endsWith("（") && detail.endsWith("）"))
                    detail = detail.substring(0, detail.length() - 1) + ")";
                return prefix + diagnosticMessage(detail);
            }
        for (String key : DIAGNOSTIC_SUFFIXES)
            if (original.endsWith(key))
                return diagnosticMessage(original.substring(0, original.length() - key.length()))
                        + text(MESSAGES.get(key));
        if (original.matches("[0-9]+ 份"))
            return original.substring(0, original.length() - 2) + text(R.string.sample_core_message_091);
        if (original.contains("\n")) {
            String[] lines = original.split("\n", -1);
            for (int i = 0; i < lines.length; i++) lines[i] = diagnosticMessage(lines[i]);
            return android.text.TextUtils.join("\n", lines);
        }
        return original;
    }

    public static String meal(String stored) {
        return deviceOption(stored);
    }

    public static String deviceOption(String stored) {
        Integer resource = MESSAGES.get(stored);
        return resource == null ? stored : text(resource);
    }

    private static boolean containsChinese(String text) {
        for (int i = 0; i < text.length(); i++)
            if (Character.UnicodeScript.of(text.charAt(i)) == Character.UnicodeScript.HAN)
                return true;
        return false;
    }

    private static Map<String, Integer> messages() {
        Map<String, Integer> messages = new LinkedHashMap<>();
        messages.put("人脸原图尺寸无效", R.string.sample_core_message_000);
        messages.put("人脸检测框无效", R.string.sample_core_message_001);
        messages.put("人脸检测框没有画内面积", R.string.sample_core_message_002);
        messages.put("SDK 返回的人脸识别结果无效", R.string.sample_core_message_003);
        messages.put("SDK 连接已变化，请重新操作", R.string.sample_core_message_004);
        messages.put("人脸样本编号无效", R.string.sample_core_message_005);
        messages.put("该样本不属于当前人员，请刷新样本列表", R.string.sample_core_message_006);
        messages.put("请选择在职人员", R.string.sample_core_message_007);
        messages.put("人脸服务未就绪，请检查当前 SDK 的人脸模型、授权与连接", R.string.sample_core_message_008);
        messages.put("人脸 SDK 调用必须在后台线程执行", R.string.sample_core_message_009);
        messages.put("人脸 SDK 客户端已关闭或调用线程发生变化", R.string.sample_core_message_010);
        messages.put("，请在 SDK 连接页检查激活和模型", R.string.sample_core_message_011);
        messages.put("识别服务忙碌，请稍后再试", R.string.sample_core_message_012);
        messages.put("SDK 连接已变化，请重新拍照", R.string.sample_core_message_013);
        messages.put("学习结果未知，请查看样本后再操作", R.string.sample_core_message_014);
        messages.put("未检测到菜品，请调整摆放后重拍", R.string.sample_core_message_015);
        messages.put("未连接识物 SDK，请检查安装与连接地址", R.string.sample_core_message_016);
        messages.put("SDK 初始化未收到回执", R.string.sample_core_message_017);
        messages.put("SDK 状态未收到回执", R.string.sample_core_message_018);
        messages.put("检测结果未确认，请重拍", R.string.sample_core_message_019);
        messages.put("样本列表未收到回执", R.string.sample_core_message_020);
        messages.put("遗忘未收到回执", R.string.sample_core_message_021);
        messages.put("删除未收到回执", R.string.sample_core_message_022);
        messages.put("识别未收到回执", R.string.sample_core_message_023);
        messages.put("请只放置一道菜品，也可手工填写菜品名称", R.string.sample_core_message_024);
        messages.put("未识别到已学习菜品", R.string.sample_core_message_025);
        messages.put("识别编码 ", R.string.sample_core_message_026);
        messages.put("，菜名读取失败，请手工确认", R.string.sample_core_message_027);
        messages.put("分类编码对应多个菜品，请手工确认", R.string.sample_core_message_028);
        messages.put(" 尚无对应菜名，请手工确认", R.string.sample_core_message_029);
        messages.put("正在连接识物 SDK", R.string.sample_core_message_030);
        messages.put("模型下载 ", R.string.sample_core_message_031);
        messages.put("SDK 未连接", R.string.sample_core_message_032);
        messages.put("识别服务已就绪", R.string.sample_core_message_033);
        messages.put("设备待激活", R.string.sample_core_message_034);
        messages.put("正在读取设备状态", R.string.sample_core_message_035);
        messages.put("模型准备中", R.string.sample_core_message_036);
        messages.put("授权服务暂不可用", R.string.sample_core_message_037);
        messages.put("识别服务启动中", R.string.sample_core_message_038);
        messages.put("设备已停用", R.string.sample_core_message_039);
        messages.put("识别服务暂未就绪", R.string.sample_core_message_040);
        messages.put("识别确认次数须在 1 至 10 之间", R.string.sample_core_message_041);
        messages.put("留样照片编号无效", R.string.sample_core_message_042);
        messages.put("留样照片目录创建失败", R.string.sample_core_message_043);
        messages.put("留样照片已存在，不能覆盖", R.string.sample_core_message_044);
        messages.put("留样照片保存失败", R.string.sample_core_message_045);
        messages.put("留样照片校验信息缺失", R.string.sample_core_message_046);
        messages.put("留样照片不存在或已丢失", R.string.sample_core_message_047);
        messages.put("留样照片文件大小无效", R.string.sample_core_message_048);
        messages.put("留样照片文件过大", R.string.sample_core_message_049);
        messages.put("留样照片校验失败，文件已变化", R.string.sample_core_message_050);
        messages.put("留样照片路径无效", R.string.sample_core_message_051);
        messages.put("留样照片路径超出私有目录", R.string.sample_core_message_052);
        messages.put("本次留样识别照片无效，请重新识别", R.string.sample_core_message_053);
        messages.put("本次留样识别照片无法解码，请重新识别", R.string.sample_core_message_054);
        messages.put("留样照片校验不可用", R.string.sample_core_message_055);
        messages.put("人脸身份凭证不完整", R.string.sample_core_message_056);
        messages.put("人脸凭证目录创建失败", R.string.sample_core_message_057);
        messages.put("人脸凭证已被其他登记使用", R.string.sample_core_message_058);
        messages.put("本次留样尚未保存人脸识别图片，请重新识别", R.string.sample_core_message_059);
        messages.put("人脸凭证不属于本次登记", R.string.sample_core_message_060);
        messages.put("人脸凭证与本次识别身份不一致，请重新识别", R.string.sample_core_message_061);
        messages.put("人脸识别凭证不存在，请重新识别", R.string.sample_core_message_062);
        messages.put("人脸凭证信息无效", R.string.sample_core_message_063);
        messages.put("本次人脸识别图片已丢失，请重新识别", R.string.sample_core_message_064);
        messages.put("人脸识别图片过大", R.string.sample_core_message_065);
        messages.put("人脸识别图片校验失败，请重新识别", R.string.sample_core_message_066);
        messages.put("人脸凭证令牌无效", R.string.sample_core_message_067);
        messages.put("人脸凭证路径无效", R.string.sample_core_message_068);
        messages.put("人脸识别图片无效", R.string.sample_core_message_069);
        messages.put("人脸识别图片无法解码", R.string.sample_core_message_070);
        messages.put("人脸识别图片校验不可用", R.string.sample_core_message_071);
        messages.put("本次留样凭证归属无效", R.string.sample_core_message_072);
        messages.put("人脸识别凭证处理失败", R.string.sample_core_message_073);
        messages.put("人脸凭证读写必须在后台执行", R.string.sample_core_message_074);
        messages.put("人员资料不存在", R.string.sample_core_message_075);
        messages.put("人员身份编号保存失败", R.string.sample_core_message_076);
        messages.put("资料类型无效", R.string.sample_core_message_077);
        messages.put("名称须为1至50个字符", R.string.sample_core_message_078);
        messages.put("保存资料失败", R.string.sample_core_message_079);
        messages.put("该人员已停用，请在人员管理中启用", R.string.sample_core_message_080);
        messages.put("菜品资料编号无效", R.string.sample_core_message_081);
        messages.put("请选择有效的出餐档口", R.string.sample_core_message_082);
        messages.put("菜品资料不存在", R.string.sample_core_message_083);
        messages.put("已存在同名菜品，请编辑原菜品", R.string.sample_core_message_084);
        messages.put("菜品资料保存失败", R.string.sample_core_message_085);
        messages.put("菜品删除失败", R.string.sample_core_message_086);
        messages.put("资料不存在", R.string.sample_core_message_087);
        messages.put("已存在同名资料", R.string.sample_core_message_088);
        messages.put("人脸样本状态无效", R.string.sample_core_message_089);
        messages.put("今日已留样 ", R.string.sample_core_message_090);
        messages.put(" 份", R.string.sample_core_message_091);
        messages.put("留样记录保存失败", R.string.sample_core_message_092);
        messages.put("电子秤", R.string.sample_core_message_093);
        messages.put("新留样必须使用电子秤重量", R.string.sample_core_message_094);
        messages.put("请重新识别有效的留样人员", R.string.sample_core_message_095);
        messages.put("这条历史留样没有保存识别照片", R.string.sample_core_message_096);
        messages.put("本次留样没有人脸识别图片", R.string.sample_core_message_097);
        messages.put("留样记录不存在", R.string.sample_core_message_098);
        messages.put("USB串口", R.string.sample_core_message_099);
        messages.put("设备串口", R.string.sample_core_message_100);
        messages.put("顶尖秤体", R.string.sample_core_message_101);
        messages.put("USB 串口", R.string.sample_core_message_102);
        messages.put("顶尖 Aclas", R.string.sample_core_message_103);
        messages.put("触为", R.string.sample_core_message_104);
        messages.put("关闭", R.string.sample_core_message_105);
        messages.put("尺寸不能为负", R.string.sample_core_message_106);
        messages.put("后置摄像头", R.string.sample_core_message_107);
        messages.put("前置摄像头", R.string.sample_core_message_108);
        messages.put("系统摄像头", R.string.sample_core_message_109);
        messages.put("枚举相机失败", R.string.sample_core_message_110);
        messages.put("读取尺寸失败", R.string.sample_core_message_111);
        messages.put("请在系统设置中允许相机权限", R.string.sample_core_message_112);
        messages.put("所选原生相机不可用", R.string.sample_core_message_113);
        messages.put("原生相机连接已断开", R.string.sample_core_message_114);
        messages.put("原生相机打开失败（", R.string.sample_core_message_115);
        messages.put("原生相机启动超时", R.string.sample_core_message_116);
        messages.put("原生相机打开失败：", R.string.sample_core_message_117);
        messages.put("原生相机采集失败：", R.string.sample_core_message_118);
        messages.put("原生相机不支持此预览组合，请调整分辨率", R.string.sample_core_message_119);
        messages.put("原生相机会话创建失败：", R.string.sample_core_message_120);
        messages.put("原生相机图像读取失败：", R.string.sample_core_message_121);
        messages.put("未知相机类型", R.string.sample_core_message_122);
        messages.put("USB 相机授权已取消", R.string.sample_core_message_123);
        messages.put("USB 相机已断开", R.string.sample_core_message_124);
        messages.put("USB 相机打开失败：", R.string.sample_core_message_125);
        messages.put("学习图片无效，请重新拍摄", R.string.sample_core_message_126);
        messages.put("物料检测框无效，请重新拍摄", R.string.sample_core_message_127);
        messages.put("学习小图编码失败，请重新拍摄", R.string.sample_core_message_128);
        messages.put("NV21 图像尺寸或数据不合法", R.string.sample_core_message_129);
        messages.put("转换器已释放", R.string.sample_core_message_130);
        messages.put("YUV 裁剪必须为偶数边界", R.string.sample_core_message_131);
        messages.put("只支持直角旋转", R.string.sample_core_message_132);
        messages.put("留样档口：", R.string.sample_core_message_133);
        messages.put("留样餐次：", R.string.sample_core_message_134);
        messages.put("厨师：", R.string.sample_core_message_135);
        messages.put("菜品名称：", R.string.sample_core_message_136);
        messages.put("留样克数：", R.string.sample_core_message_137);
        messages.put("留样时间：", R.string.sample_core_message_138);
        messages.put("留样人：", R.string.sample_core_message_139);
        messages.put("食品留样标签", R.string.sample_core_message_140);
        messages.put("打印任务已关闭", R.string.sample_core_message_141);
        messages.put("打印记录无效", R.string.sample_core_message_142);
        messages.put("打印请求保存失败，未发送打印数据", R.string.sample_core_message_143);
        messages.put("打印请求凭证保存失败", R.string.sample_core_message_144);
        messages.put("请先选择可用的顶尖秤串口", R.string.sample_core_message_145);
        messages.put("顶尖秤连接失败：", R.string.sample_core_message_146);
        messages.put("顶尖秤读数无效", R.string.sample_core_message_147);
        messages.put("请选择有效的设备串口路径", R.string.sample_core_message_148);
        messages.put("设备串口没有读写权限，请检查设备系统配置", R.string.sample_core_message_149);
        messages.put("串口已关闭", R.string.sample_core_message_150);
        messages.put("设备串口连接失败：", R.string.sample_core_message_151);
        messages.put("未获电子秤 USB 权限，请授权后再留样", R.string.sample_core_message_152);
        messages.put("未找到配置的电子秤，请连接后再留样", R.string.sample_core_message_153);
        messages.put("电子秤无法打开", R.string.sample_core_message_154);
        messages.put("电子秤连接中断：", R.string.sample_core_message_155);
        messages.put("恒定", R.string.sample_core_message_156);
        messages.put("不支持的语言模式", R.string.sample_core_message_157);
        messages.put("选项文案和值数量不一致", R.string.sample_core_message_158);
        messages.put("人脸确认次数必须为正数", R.string.sample_core_message_159);
        messages.put("小时须为 0 到 23", R.string.sample_core_message_160);
        messages.put("早餐", R.string.sample_core_message_161);
        messages.put("午餐", R.string.sample_core_message_162);
        messages.put("晚餐", R.string.sample_core_message_163);
        messages.put("加餐", R.string.sample_core_message_164);
        messages.put("留样人脸身份不完整", R.string.sample_core_message_165);
        messages.put("菜品确认次数须为 1 到 10", R.string.sample_core_message_166);
        messages.put("请完整填写留样信息，每项最多40字", R.string.sample_core_message_167);
        messages.put("请输入有效的留样克数", R.string.sample_core_message_168);
        messages.put("留样克数须大于0且不超过100000g", R.string.sample_core_message_169);
        messages.put("菜品样本未收到回执", R.string.sample_translation_dish_samples_no_reply);
        messages.put("菜品样本分页异常", R.string.sample_translation_dish_samples_page_invalid);
        messages.put("人脸样本地址无效", R.string.sample_translation_face_sample_address_invalid);
        messages.put("人脸样本原图不可用", R.string.sample_translation_face_sample_original_unavailable);
        messages.put("人脸原图过大", R.string.sample_translation_face_original_too_large);
        messages.put("人脸原图解码失败", R.string.sample_translation_face_original_decode_failed);
        messages.put("样本图片读取失败", R.string.sample_translation_sample_image_read_failed);
        messages.put("样本原图过大", R.string.sample_translation_sample_original_too_large);
        return messages;
    }
}
