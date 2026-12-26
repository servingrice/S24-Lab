# S24 Local Lab の開発を別の Windows PC で始める

対象は Windows 10 / 11 x64。新しい PC では GitHub の main から開始します。Android Studio は SDK と Java のために使います。Gradle プロジェクトではありません。

## 初回だけ

1. [Git for Windows](https://git-scm.com/download/win)、[PowerShell 7](https://github.com/PowerShell/PowerShell/releases)、[Android Studio](https://developer.android.com/studio) をインストールします。Android Studio の初回セットアップを完了します。
2. Android Studio の SDK Manager → SDK Tools で Android SDK Command-line Tools (latest) を入れます。SDK が標準外なら ANDROID_HOME、別の JDK 17 以上を使う場合は JAVA_HOME を設定します。日本語や空白のあるパスで NDK が失敗した場合は C:\Android\Sdk など短い英数字のパスを使います。
3. 次のコマンドでソースを取得します。すでに作業中のコピーがあれば、そのフォルダを開いて末尾の引き継ぎ手順を確認してください。
4. PowerShell 7 で以下を実行します。取得済みの場合は S24-Lab フォルダで最後の行だけ実行します。SDK のライセンスが表示された場合は内容を確認して判断してください。

~~~powershell
git clone https://github.com/servingrice/S24-Lab.git
cd S24-Lab
./dev.ps1 -InstallSdk
~~~

初回はネット接続が必要です。Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358、CMake 3.22.1、Platform Tools を使用します。手動導入時は SDK Manager で Show Package Details を有効にします。llama.cpp b8850 は GitHub、WebRTC 150.7871.10 は Maven Central から取得します。モデルは別途端末で選択します。

## 日々の作業

~~~powershell
./dev.ps1 -CheckOnly   # 環境とJavaテスト5件
./dev.ps1              # 通常ビルド
./dev.ps1 -JavaOnly    # 初回成功後、Javaやリソースのみ変更した場合
~~~

出力は Local-Lab-dev.apk。USBデバッグを許可した端末で試す場合は以下を実行します。

~~~powershell
. ./toolchain.ps1
adb devices
adb install -r ./Local-Lab-dev.apk
~~~

複数台ある場合は adb -s 端末ID install -r ./Local-Lab-dev.apk を使います。開発版 S24 Local Lab Dev は jp.local.probe.dev です。配布版の履歴、設定、モデルへのアクセス権は引き継ぎません。LINEの共有先でも Dev を選んでください。配布版の削除は不要です。dev.jks は再ビルドにも必要なローカルテスト鍵です。公開や配布には使わないでください。

## 開発の引き継ぎ

Codex では復元した S24-Lab をプロジェクトとして開きます。画面は Main.java と LabScreen.java、トークは Talk.java、LINE共有は LineShare.java と LineImport.java、履歴解析は LineHistory.java、会話のタイミングは Rhythm.java と Conversation.java、推論は InferService.java と probe.cpp、Termux は signal_server.py です。Javaファイルを追加したら p2p.ps1 の javac の対象も更新します。サーバーのテストには別途 Python 3 を使います。

~~~powershell
git status
git fetch origin
git log --oneline -3
~~~

新しいクローンでは main に開発環境が含まれます。[AGENTS.md](AGENTS.md) に各機能の経緯とテスト項目があります。開発を別PCに渡すときは、対象の変更だけをコミットし、GitHub への書き込み権限のあるアカウントで作業ブランチを push します。移動先では同じブランチを開き、未保存の変更がないことを確認して git pull --ff-only で同期します。

旧移行パックの dev/windows は main と別履歴です。作業中の変更を保存したうえで git fetch origin を実行し、git diff HEAD origin/main で差分を確認してください。独自の変更がなければ git switch main で main に移り、git pull --ff-only で更新できます。独自の変更は別ブランチに残し、必要なコミットだけを新しい main から分岐したブランチに取り込みます。秘密鍵、実トーク履歴、招待コードは追加しないでください。
