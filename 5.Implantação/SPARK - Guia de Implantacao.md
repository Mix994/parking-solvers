# Guia de Implantação — SmartPark

## 1. Instalação Rápida (APK Pronto — AWS)
Para testar ou utilizar o aplicativo conectado diretamente à API em produção na AWS, instale o APK disponível neste diretório:
- [`5.Implantação/SmartPark-v2.0-aws.apk`](SmartPark-v2.0-aws.apk) (versão `2.1`, compatível com **Android 7.0 / API 24** ou superior).
- O aplicativo conta com verificação de atualização in-app via `GET /app/versao`.

---

## 2. Pré-requisitos para Ambiente Local
- **Android Studio** (compatível com Gradle 9.6 / AGP 9.5 / JDK 11+).
- **Android SDK** com `compileSdk = 37`, `minSdk = 24` e emulador ou dispositivo físico.
- **Java 21** e **Docker** (para executar o PostgreSQL 16 e a API Spring Boot em `3.Servidor-API/`).

---

## 3. Subir a API Spring Boot Local (`3.Servidor-API/`)
```powershell
cd "3.Servidor-API"
docker compose up -d
.\gradlew.bat bootRun
```
- Para subir API + PostgreSQL juntos em containers: `docker compose --profile full up -d --build`.
- No perfil padrão `dev`, se o banco estiver vazio, o componente `AdminInicialDev` cria automaticamente a conta inicial `admin` / `admin123`.
- Para implantação em produção (`SPRING_PROFILES_ACTIVE=prod`), variáveis de ambiente e deploy em AWS EC2 com Caddy HTTPS, consulte [`3.Servidor-API/README.md`](../3.Servidor-API/README.md).

---

## 4. Compilar, Testar e Instalar o App Android (`3.Implementacao/`)
1. Clone o repositório com o submódulo:
   ```powershell
   git clone --recurse-submodules https://github.com/Mix994/parking-solvers.git
   ```
2. Em desenvolvimento local (`debug`), conecte o emulador ou celular físico via USB e habilite o túnel local:
   ```powershell
   adb reverse tcp:8080 tcp:8080
   ```
3. No terminal, a partir de `3.Implementacao/`:
   ```powershell
   # Executar todos os testes unitários
   .\gradlew.bat testDebugUnitTest

   # Gerar APK debug (aponta para http://127.0.0.1:8080/ por padrão)
   .\gradlew.bat assembleDebug

   # Gerar APK release apontando para a API em produção (HTTPS obrigatório)
   .\gradlew.bat assembleRelease -PAPI_BASE_URL=https://sua-api.seudominio.com/
   ```
4. Para instalar o APK de debug gerado:
   - Pelo Android Studio: selecione `3.Implementacao/` e clique em **Run (`Shift + F10`)**.
   - Via ADB:
     ```powershell
     adb install -r "3.Implementacao\app\build\outputs\apk\debug\app-debug.apk"
     ```
