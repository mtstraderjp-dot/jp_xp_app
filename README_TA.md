# JP XP – முழுமையான Android Project

இந்த Project-ல் JP XP தனிப்பட்ட வரவு-செலவு கணக்கு செயலியின் முதல் முழுமையான செயல்பாட்டு பதிப்பு அமைக்கப்பட்டுள்ளது.

## சேர்க்கப்பட்டுள்ளவை
- Room Local Database: offline-ல் accounts மற்றும் transactions சேமிப்பு
- Home dashboard: மொத்த இருப்பு; அழுத்தினால் account-wise இருப்பு
- Income / Expense / Transfer சேர்த்தல்
- Transaction பட்டியல், Edit / Delete
- Account உருவாக்குதல்
- Date range Report: Income / Expense / Both
- PDF report export
- JSON backup / restore (Full Replace)
- Backup-ஐ Android file picker மூலம் சேமித்தல்; Google Drive app நிறுவியிருந்தால் Drive-ஐத் தேர்வு செய்யலாம்
- PIN அமைத்தல் மற்றும் Fingerprint/Biometric unlock prompt
- Language toggle (தமிழ் / English), Light/Dark/System theme தேர்வு
- GitHub Actions workflow மூலம் APK build

## APK உருவாக்குவது – இலவச GitHub Actions
1. GitHub account உருவாக்கவும் / Sign in செய்யவும்.
2. புதிய **Public Repository** உருவாக்கவும் (எ.கா. `jp-xp-app`).
3. இந்த ZIP-ஐ extract செய்து உள்ளே உள்ள எல்லா files/folders-ஐ repository-க்கு upload செய்யவும்.
4. `Actions` tab-ல் workflow-ஐ enable செய்யவும்.
5. `Build JP XP APK` workflow-ஐத் தேர்வு செய்து `Run workflow` அழுத்தவும்.
6. Build முடிந்ததும் கீழே உள்ள Artifacts பகுதியில் `JP-XP-debug-apk` ZIP-ஐ download செய்யவும்.
7. ZIP-ஐ extract செய்து `app-debug.apk`-ஐ Android phone-ல் திறந்து install செய்யவும். Android கேட்டால் அந்த browser/file manager-க்கு Install unknown apps அனுமதி அளிக்கவும்.

## முக்கியமான நேர்மை குறிப்பு
இந்த சூழலில் Android SDK/Gradle கிடைக்காததால் இங்கு APK-ஐ compile செய்து சோதிக்க இயலவில்லை. அதனால் இதை tested APK என்று கூறவில்லை. GitHub Actions workflow சேர்க்கப்பட்டுள்ளது; முதல் build-ல் ஏதேனும் dependency/build error வந்தால் அதன் log அடிப்படையில் சரிசெய்ய வேண்டும்.

## பாதுகாப்பு / வரம்புகள்
- தரவு சாதனத்தில் மட்டுமே சேமிக்கப்படுகிறது; தானியங்கி cloud sync இல்லை.
- Google Drive backup என்பது Android Save dialog-ல் Drive-ஐத் தேர்வு செய்து கைமுறையாக சேமிப்பது.
- Backup-ல் PIN சேமிக்கப்படாது; புதிய நிறுவலில் PIN மீண்டும் அமைக்க வேண்டும்.
- Biometric வசதி சாதனத்தில் fingerprint/biometric enrollment மற்றும் Android ஆதரவு இருந்தால் செயல்படும்; இல்லையெனில் PIN பயன்படுத்தவும்.
- Restore ஏற்கெனவே உள்ள எல்லா account/transaction தரவையும் மாற்றும்; உறுதிப்படுத்தல் கேட்கப்படும்.
- இது தனிப்பட்ட பயன்பாட்டுக்கான ஆரம்ப பதிப்பு; வெளியீட்டுக்கு முன் நிஜ சாதனத்தில் பரிசோதிக்கவும்.
