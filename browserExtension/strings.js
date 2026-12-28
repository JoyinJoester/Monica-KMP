// The extension is installed independently of the desktop resource bundle.
const labels = {
  en: ['Autofill and passkeys', 'Fill login', 'Fill verification code', 'Save or update password', 'Connected', 'Connects on demand', 'Unlock Monica and confirm each request. Submit the form yourself.', 'Select a single form and check its fields.', 'Unable to connect on this page.'],
  zh: ['自动填充和通行密钥', '填充登录信息', '填充验证码', '保存或更新密码', '已连接', '按需连接', '请先解锁 Monica，逐次确认请求。表单由你手动提交。', '请选中一个表单并检查输入内容。', '此页面无法连接。'],
  'zh-TW': ['自動填入和通行密鑰', '填入登入資訊', '填入驗證碼', '儲存或更新密碼', '已連線', '按需連線', '請先解鎖 Monica，逐次確認請求，再自行送出表單。', '請選取一個表單並檢查輸入內容。', '此頁面無法連線。'],
  'zh-HK': ['自動填寫及通行密鑰', '填寫登入資料', '填寫驗證碼', '儲存或更新密碼', '已連線', '按需要連線', '請先解鎖 Monica，逐次確認要求，再自行提交表格。', '請選取一個表格並檢查輸入內容。', '此頁面無法連線。'],
  lzh: ['自填及通行密鑰', '填帳密', '填驗證碼', '存或更密碼', '已連', '需時乃連', '先啟 Monica，逐請而允，自呈其表。', '請擇一表，核其所填。', '此頁未能連通。'],
  ja: ['自動入力とパスキー', 'ログイン情報を入力', '確認コードを入力', 'パスワードを保存・更新', '接続済み', '必要時に接続', 'Monica のロックを解除し、リクエストごとに確認してください。送信は手動です。', 'フォームを一つ選び、入力内容を確認してください。', 'このページでは接続できません。'],
  ko: ['자동 완성 및 패스키', '로그인 정보 입력', '인증 코드 입력', '비밀번호 저장 또는 변경', '연결됨', '필요할 때 연결', 'Monica 잠금을 풀고 요청마다 확인하세요. 양식은 직접 제출하세요.', '양식 하나를 선택하고 입력 내용을 확인하세요.', '이 페이지에서는 연결할 수 없습니다.'],
  ar: ['الملء التلقائي ومفاتيح المرور', 'ملء بيانات الدخول', 'ملء رمز التحقق', 'حفظ كلمة المرور أو تحديثها', 'متصل', 'الاتصال عند الطلب', 'افتح قفل Monica وأكّد كل طلب. أرسل النموذج بنفسك.', 'اختر نموذجًا واحدًا وتحقق من الحقول.', 'تعذّر الاتصال في هذه الصفحة.'],
  de: ['Autofill und Passkeys', 'Anmeldedaten eintragen', 'Bestätigungscode eintragen', 'Passwort speichern oder ändern', 'Verbunden', 'Verbindung bei Bedarf', 'Monica entsperren und jede Anfrage bestätigen. Formular selbst absenden.', 'Ein Formular auswählen und Eingaben prüfen.', 'Auf dieser Seite ist keine Verbindung möglich.'],
  es: ['Autorrelleno y llaves de acceso', 'Rellenar inicio de sesión', 'Rellenar código de verificación', 'Guardar o actualizar contraseña', 'Conectado', 'Conexión bajo demanda', 'Desbloquea Monica y confirma cada solicitud. Envía el formulario manualmente.', 'Selecciona un formulario y revisa los campos.', 'No se puede conectar en esta página.'],
  fr: ['Remplissage et clés d’accès', 'Remplir les identifiants', 'Remplir le code de vérification', 'Enregistrer ou modifier le mot de passe', 'Connecté', 'Connexion à la demande', 'Déverrouillez Monica et confirmez chaque demande. Envoyez vous-même le formulaire.', 'Sélectionnez un formulaire et vérifiez ses champs.', 'Connexion impossible sur cette page.'],
  id: ['Isi otomatis dan kunci sandi', 'Isi data masuk', 'Isi kode verifikasi', 'Simpan atau perbarui kata sandi', 'Terhubung', 'Terhubung saat diperlukan', 'Buka kunci Monica dan konfirmasi setiap permintaan. Kirim formulir sendiri.', 'Pilih satu formulir dan periksa isiannya.', 'Tidak dapat terhubung di halaman ini.'],
  it: ['Compilazione automatica e passkey', 'Compila accesso', 'Inserisci codice di verifica', 'Salva o aggiorna password', 'Connesso', 'Connessione su richiesta', 'Sblocca Monica e conferma ogni richiesta. Invia il modulo manualmente.', 'Seleziona un modulo e controlla i campi.', 'Connessione non disponibile su questa pagina.'],
  pl: ['Autouzupełnianie i klucze dostępu', 'Uzupełnij dane logowania', 'Wpisz kod weryfikacyjny', 'Zapisz lub zmień hasło', 'Połączono', 'Połączenie na żądanie', 'Odblokuj Monica i potwierdź każde żądanie. Wyślij formularz samodzielnie.', 'Wybierz jeden formularz i sprawdź pola.', 'Nie można połączyć się na tej stronie.'],
  pt: ['Preenchimento e chaves de acesso', 'Preencher início de sessão', 'Preencher código de verificação', 'Guardar ou atualizar palavra-passe', 'Ligado', 'Ligação a pedido', 'Desbloqueie a Monica e confirme cada pedido. Envie o formulário manualmente.', 'Selecione um formulário e verifique os campos.', 'Não é possível ligar nesta página.'],
  'pt-BR': ['Preenchimento e chaves de acesso', 'Preencher login', 'Preencher código de verificação', 'Salvar ou atualizar senha', 'Conectado', 'Conexão sob demanda', 'Desbloqueie a Monica e confirme cada solicitação. Envie o formulário manualmente.', 'Selecione um formulário e verifique os campos.', 'Não é possível conectar nesta página.'],
  ru: ['Автозаполнение и ключи доступа', 'Заполнить данные входа', 'Ввести код подтверждения', 'Сохранить или обновить пароль', 'Подключено', 'Подключение по запросу', 'Разблокируйте Monica и подтвердите каждый запрос. Отправьте форму вручную.', 'Выберите одну форму и проверьте поля.', 'На этой странице подключиться не удалось.'],
  tr: ['Otomatik doldurma ve geçiş anahtarları', 'Giriş bilgilerini doldur', 'Doğrulama kodunu doldur', 'Parolayı kaydet veya güncelle', 'Bağlı', 'İstek üzerine bağlanır', 'Monica kilidini açın ve her isteği onaylayın. Formu kendiniz gönderin.', 'Tek bir form seçip alanları kontrol edin.', 'Bu sayfada bağlanılamıyor.'],
  vi: ['Tự động điền và khóa truy cập', 'Điền thông tin đăng nhập', 'Điền mã xác minh', 'Lưu hoặc cập nhật mật khẩu', 'Đã kết nối', 'Kết nối khi cần', 'Mở khóa Monica và xác nhận từng yêu cầu. Tự gửi biểu mẫu.', 'Chọn một biểu mẫu và kiểm tra các trường.', 'Không thể kết nối trên trang này.']
};

export function popupStrings(locale) {
  const key = locale.startsWith('zh-Hant') ? 'zh-TW' : locale;
  const [integration, fill, otp, save, connected, idle, help, fields, error] =
    labels[key] || labels[key.split('-')[0]] || labels.en;
  return { integration, fill, otp, save, connected, idle, help, fields, error };
}
