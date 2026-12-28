use gpui::*;
use std::path::PathBuf;
use std::process::Command;

#[derive(Clone, Copy, PartialEq, Eq)]
enum Lang {
    En,
    Zh,
    Ja,
    Es,
    Ko,
    Ru,
    Fr,
    Pt,
}

impl Lang {
    const ALL: [Lang; 8] = [
        Lang::En,
        Lang::Zh,
        Lang::Ja,
        Lang::Es,
        Lang::Ko,
        Lang::Ru,
        Lang::Fr,
        Lang::Pt,
    ];

    fn code(self) -> &'static str {
        match self {
            Lang::En => "en",
            Lang::Zh => "zh",
            Lang::Ja => "ja",
            Lang::Es => "es",
            Lang::Ko => "ko",
            Lang::Ru => "ru",
            Lang::Fr => "fr",
            Lang::Pt => "pt",
        }
    }

    fn label(self) -> &'static str {
        match self {
            Lang::En => "English",
            Lang::Zh => "简体中文",
            Lang::Ja => "日本語",
            Lang::Es => "Español",
            Lang::Ko => "한국어",
            Lang::Ru => "Русский",
            Lang::Fr => "Français",
            Lang::Pt => "Português",
        }
    }

    fn next(self) -> Lang {
        let idx = Self::ALL.iter().position(|&l| l == self).unwrap_or(0);
        Self::ALL[(idx + 1) % Self::ALL.len()]
    }

    fn subtitle(self) -> &'static str {
        match self {
            Lang::En => "Native GPUI desktop shell — invokes local Kiln sidecar",
            Lang::Zh => "原生 GPUI 桌面端壳 — 调用本地 Kiln 核心引擎",
            Lang::Ja => "ネイティブ GPUI デスクトップシェル — ローカル Kiln 連携",
            Lang::Es => "Interfaz nativa GPUI — usa el motor local Kiln",
            Lang::Ko => "네이티브 GPUI 데스크톱 셸 — 로컬 Kiln 엔진 호출",
            Lang::Ru => "Нативный интерфейс GPUI — локальное ядро Kiln",
            Lang::Fr => "Interface native GPUI — moteur local Kiln",
            Lang::Pt => "Interface nativa GPUI — motor local Kiln",
        }
    }

    fn pick_file(self) -> &'static str {
        match self {
            Lang::En => "Choose Model",
            Lang::Zh => "选择模型",
            Lang::Ja => "モデル選択",
            Lang::Es => "Elegir modelo",
            Lang::Ko => "모델 선택",
            Lang::Ru => "Выбрать модель",
            Lang::Fr => "Choisir un modèle",
            Lang::Pt => "Escolher modelo",
        }
    }

    fn inspect(self) -> &'static str {
        match self {
            Lang::En => "Inspect",
            Lang::Zh => "检视",
            Lang::Ja => "確認",
            Lang::Es => "Inspeccionar",
            Lang::Ko => "검사",
            Lang::Ru => "Проверить",
            Lang::Fr => "Inspecter",
            Lang::Pt => "Inspecionar",
        }
    }

    fn convert(self) -> &'static str {
        match self {
            Lang::En => "Convert",
            Lang::Zh => "开始转换",
            Lang::Ja => "変換",
            Lang::Es => "Convertir",
            Lang::Ko => "변환",
            Lang::Ru => "Конвертировать",
            Lang::Fr => "Convertir",
            Lang::Pt => "Converter",
        }
    }

    fn plugin_status(self) -> &'static str {
        match self {
            Lang::En => "ysm-utils Status",
            Lang::Zh => "ysm-utils 状态",
            Lang::Ja => "ysm-utils 状態",
            Lang::Es => "Estado ysm-utils",
            Lang::Ko => "ysm-utils 상태",
            Lang::Ru => "Статус ysm-utils",
            Lang::Fr => "Statut ysm-utils",
            Lang::Pt => "Status ysm-utils",
        }
    }

    fn open_webui(self) -> &'static str {
        match self {
            Lang::En => "Open WebUI",
            Lang::Zh => "打开 WebUI",
            Lang::Ja => "WebUI を開く",
            Lang::Es => "Abrir WebUI",
            Lang::Ko => "WebUI 열기",
            Lang::Ru => "Открыть WebUI",
            Lang::Fr => "Ouvrir WebUI",
            Lang::Pt => "Abrir WebUI",
        }
    }
}

const TARGETS: [&str; 5] = ["ysm-zip", "ysm-dir", "bbmodel", "bedrock", "blender"];

struct KilnDesktop {
    lang: Lang,
    target_idx: usize,
    input_path: Option<PathBuf>,
    output_log: SharedString,
    jar_path: Option<PathBuf>,
    busy: bool,
}

impl KilnDesktop {
    fn new() -> Self {
        Self {
            lang: Lang::Zh,
            target_idx: 0,
            input_path: None,
            output_log: "Ready. Choose a .ysm, .mxc, .bbmodel, .cpmmodel, .figura, or .glb file.".into(),
            jar_path: locate_kiln_jar(),
            busy: false,
        }
    }

    fn run_kiln(&mut self, args: Vec<String>, cx: &mut Context<Self>) {
        let Some(jar) = self.jar_path.clone() else {
            self.output_log = "Error: kiln-all.jar not found. Build with `./gradlew build` or place kiln-all.jar next to this binary.".into();
            cx.notify();
            return;
        };
        self.busy = true;
        self.output_log = format!("Running: kiln {} ...", args.join(" ")).into();
        cx.notify();

        let task = cx.background_executor().spawn(async move {
            let java = std::env::var("JAVA_HOME")
                .ok()
                .map(|h| {
                    let bin = if cfg!(windows) { "bin/java.exe" } else { "bin/java" };
                    PathBuf::from(h).join(bin)
                })
                .filter(|p| p.is_file())
                .unwrap_or_else(|| PathBuf::from("java"));

            match Command::new(java)
                .arg("-Dfile.encoding=UTF-8")
                .arg("-jar")
                .arg(&jar)
                .args(&args)
                .output()
            {
                Ok(out) => {
                    let stdout = String::from_utf8_lossy(&out.stdout);
                    let stderr = String::from_utf8_lossy(&out.stderr);
                    if !stdout.trim().is_empty() {
                        stdout.to_string()
                    } else if !stderr.trim().is_empty() {
                        stderr.to_string()
                    } else {
                        format!("Exited with status {}", out.status)
                    }
                }
                Err(err) => format!("Failed to invoke Java runtime: {err}"),
            }
        });

        cx.spawn(async move |this, cx| {
            let text = task.await;
            let _ = this.update(cx, |state, cx| {
                state.busy = false;
                state.output_log = text.into();
                cx.notify();
            });
        })
        .detach();
    }
}

fn locate_kiln_jar() -> Option<PathBuf> {
    if let Ok(env_jar) = std::env::var("KILN_JAR") {
        let p = PathBuf::from(env_jar);
        if p.is_file() {
            return Some(p);
        }
    }
    let candidates = [
        PathBuf::from("kiln-all.jar"),
        PathBuf::from("build/libs/kiln-0.1.0-all.jar"),
        PathBuf::from("../build/libs/kiln-0.1.0-all.jar"),
    ];
    for c in candidates {
        if c.is_file() {
            return Some(c);
        }
    }
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            let sibling = dir.join("kiln-all.jar");
            if sibling.is_file() {
                return Some(sibling);
            }
        }
    }
    None
}

impl Render for KilnDesktop {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let target = TARGETS[self.target_idx];
        let picked = self
            .input_path
            .as_ref()
            .map(|p| p.display().to_string())
            .unwrap_or_else(|| "(no file selected)".to_string());
        let os_badge = format!("{}/{}", std::env::consts::OS, std::env::consts::ARCH);
        let jar_note = self
            .jar_path
            .as_ref()
            .map(|p| p.display().to_string())
            .unwrap_or_else(|| "kiln-all.jar not found".to_string());

        div()
            .flex()
            .flex_col()
            .size_full()
            .p_5()
            .gap_4()
            .bg(rgb(0x0f172a))
            .text_color(rgb(0xf1f5f9))
            // Header
            .child(
                div()
                    .flex()
                    .justify_between()
                    .items_center()
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap_1()
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap_2()
                                    .text_xl()
                                    .font_weight(FontWeight::BOLD)
                                    .child("Kiln Desktop")
                                    .child(
                                        div()
                                            .px_2()
                                            .py_0p5()
                                            .rounded_full()
                                            .bg(rgb(0x14532d))
                                            .text_xs()
                                            .text_color(rgb(0x4ade80))
                                            .child(format!("GPUI · {os_badge}")),
                                    ),
                            )
                            .child(
                                div()
                                    .text_sm()
                                    .text_color(rgb(0x94a3b8))
                                    .child(self.lang.subtitle()),
                            ),
                    )
                    .child(
                        div()
                            .px_3()
                            .py_1p5()
                            .rounded_md()
                            .bg(rgb(0x1e293b))
                            .border_1()
                            .border_color(rgb(0x334155))
                            .cursor_pointer()
                            .text_sm()
                            .on_mouse_down(
                                MouseButton::Left,
                                cx.listener(|this, _, _, cx| {
                                    this.lang = this.lang.next();
                                    cx.notify();
                                }),
                            )
                            .child(format!("{} ({})", self.lang.label(), self.lang.code())),
                    ),
            )
            // Control card
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap_3()
                    .p_4()
                    .rounded_lg()
                    .bg(rgb(0x1e293b))
                    .border_1()
                    .border_color(rgb(0x334155))
                    .child(div().text_sm().text_color(rgb(0xcbd5e1)).child(picked))
                    .child(
                        div()
                            .flex()
                            .flex_wrap()
                            .gap_2()
                            .child(action_btn(self.lang.pick_file(), 0x3b82f6, cx.listener(|this, _, _, cx| {
                                if let Some(file) = rfd::FileDialog::new()
                                    .add_filter("Models", &["ysm", "mxc", "bbmodel", "cpmmodel", "cpmproject", "figura", "zip", "glb", "gltf"])
                                    .pick_file()
                                {
                                    this.input_path = Some(file);
                                    cx.notify();
                                }
                            })))
                            .child(action_btn(format!("Target: {target}"), 0x334155, cx.listener(|this, _, _, cx| {
                                this.target_idx = (this.target_idx + 1) % TARGETS.len();
                                cx.notify();
                            })))
                            .child(action_btn(self.lang.inspect(), 0x2563eb, cx.listener(|this, _, _, cx| {
                                if let Some(p) = this.input_path.clone() {
                                    this.run_kiln(
                                        vec!["info".into(), "-i".into(), p.display().to_string(), "--json".into()],
                                        cx,
                                    );
                                }
                            })))
                            .child(action_btn(self.lang.convert(), 0x16a34a, cx.listener(|this, _, _, cx| {
                                if let Some(p) = this.input_path.clone() {
                                    if let Some(out_dir) = rfd::FileDialog::new().pick_folder() {
                                        let target = TARGETS[this.target_idx].to_string();
                                        let cmd = if p.extension().and_then(|e| e.to_str()) == Some("bbmodel") {
                                            "export"
                                        } else {
                                            "unpack"
                                        };
                                        this.run_kiln(
                                            vec![
                                                cmd.into(),
                                                "-i".into(),
                                                p.display().to_string(),
                                                "-o".into(),
                                                out_dir.display().to_string(),
                                                "--to".into(),
                                                target,
                                                "--json".into(),
                                            ],
                                            cx,
                                        );
                                    }
                                }
                            })))
                            .child(action_btn(self.lang.plugin_status(), 0x475569, cx.listener(|this, _, _, cx| {
                                this.run_kiln(vec!["plugin".into(), "status".into(), "--json".into()], cx);
                            })))
                            .child(action_btn(self.lang.open_webui(), 0x475569, cx.listener(|this, _, _, cx| {
                                this.run_kiln(vec!["serve".into(), "--open".into()], cx);
                            }))),
                    )
                    .child(
                        div()
                            .text_xs()
                            .text_color(rgb(0x64748b))
                            .child(format!("JAR: {jar_note}")),
                    ),
            )
            // Output / Report viewer
            .child(
                div()
                    .flex_1()
                    .overflow_hidden()
                    .p_3()
                    .rounded_lg()
                    .bg(rgb(0x0b1220))
                    .border_1()
                    .border_color(rgb(0x334155))
                    .text_xs()
                    .text_color(rgb(0xe2e8f0))
                    .child(self.output_log.clone()),
            )
    }
}

fn action_btn(
    label: impl Into<SharedString>,
    bg_hex: u32,
    on_click: impl Fn(&MouseDownEvent, &mut Window, &mut App) + 'static,
) -> impl IntoElement {
    div()
        .px_3()
        .py_1p5()
        .rounded_md()
        .bg(rgb(bg_hex))
        .text_sm()
        .text_color(rgb(0xffffff))
        .cursor_pointer()
        .on_mouse_down(MouseButton::Left, on_click)
        .child(label.into())
}

fn main() {
    Application::new().run(|cx: &mut App| {
        let bounds = Bounds::centered(None, size(px(920.0), px(620.0)), cx);
        cx.open_window(
            WindowOptions {
                window_bounds: Some(WindowBounds::Windowed(bounds)),
                titlebar: Some(TitlebarOptions {
                    title: Some("Kiln Desktop (GPUI POC)".into()),
                    ..Default::default()
                }),
                ..Default::default()
            },
            |_, cx| cx.new(|_| KilnDesktop::new()),
        )
        .expect("open Kiln Desktop window");
    });
}
