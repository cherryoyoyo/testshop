# EasyShop｜SimpleShop 簡單購

多店商城原始碼。Spring Boot 3 / Java 21 搭配 Thymeleaf 呈現所有頁面，並以原生 JavaScript 處理購物車、LINE SDK 和表單互動。所有網站資源都由 `backend/` 提供。資料庫為 MySQL 8.4，測試信件由 Mailpit 收取。

## 本機啟動

1. 安裝並啟動 Docker Desktop 或 Docker Engine 搭配 Compose v2。
2. 解壓縮，在含 `compose.yaml` 的目錄執行：

   ```sh
   docker compose up --build -d
   docker compose logs -f backend
   ```

3. 後端顯示 `Started Market` 後，瀏覽 **http://localhost:5173**。第一次啟動會下載映像和套件，並寫入測試商店與商品。按 Ctrl+C 離開日誌後，服務繼續執行。

| 角色 | 帳號 | 密碼 | 登入後入口 |
|---|---|---|---|
| 客戶 | `customer` | `Customer123!` | hanna花藝商品列表，可切換商店 |
| hanna花藝 | `merchant` | `Merchant123!` | hanna花藝商品列表，可上架、編輯商品及管理訂單 |
| 黑皮陶藝 | `ceramics` | `Ceramics123!` | 黑皮陶藝商品列表，可上架、編輯商品及管理訂單 |
| 新店家 | `newshop` | `Newshop123!` | 空白店面，進商店設定可改名稱和上傳 Logo |
| 第三方 | `platform` | `Platform123!` | 商店總覽，可進入每間店、建立商店及管理指定人員 |

未登入與登出後會進入登入頁，商店與商品資料須登入才能存取。平台方登入後會看到商店清單與各店管理員，點店名可開啟其商品列表。登入頁的「顧客」「hanna花藝」「黑皮陶藝」「新店家」「第三方」按鈕會帶入該角色的測試帳號和密碼，再按「登入」即可。「第三方」使用平台管理員帳號。測試按鈕在 `DEMO_MODE=true` 時顯示。可開兩個不同瀏覽器設定檔，同時使用客戶與店家登入。停止服務使用 `docker compose down`，MySQL 資料與照片會保留在 Docker volumes。採用 `docker compose up -d` 可重新啟動。需要改本機埠時，複製 `.env.example` 為 `.env`，修改 `WEB_PORT`。

### 顧客入口

顧客透過同一個商品頁進入不同商家。網址的 `shop` 是商家代碼，例如 `http://localhost:5173/?shop=flower` 或 `http://localhost:5173/?shop=jewelry`。尚未登入時，登入完成後會回到所選商家。未指定商家時預設開第一家商店；店家管理員及第三方平台仍會進入各自的管理入口。

### 個別在本機開發

使用 Java 21、Maven 3.9 與 MySQL 8.4。建立 `earth` 資料庫後，依環境設定 `DB_URL`、`DB_USER`、`DB_PASSWORD`。後端啟動時會執行 `schema.sql`。

```sh
cd backend
DEMO_MODE=true mvn spring-boot:run
```

直接啟動的預設網址為 `http://localhost:8090`。Docker Compose 使用根目錄的 `.env`，預設網址為 `http://localhost:5173`。

### 指定主機上的照片資料夾

`PHOTO_HOST_DIR` 可填 Docker 主機上的絕對路徑。容器內仍使用 `/data/photos`，網址和資料庫裡的照片路徑照舊。留空會使用既有的 Docker `photos` volume。

1. 先在 Docker 主機建立資料夾，例如 `mkdir -p "$HOME/SimpleShop/photos"`。
2. 如果目前的店已上傳照片，在重新建立容器前，把原本的照片複製出來。下例使用現有的 Compose 專案名稱；請沿用你實際啟動時的名稱。

   ```sh
   docker compose -p jjjjkkkkkaaddd cp backend:/data/photos/. "$HOME/SimpleShop/photos/"
   ```

3. 編輯現有的 `.env`，新增或修改以下設定。Linux 伺服器也可以使用例如 `/srv/simpleshop/photos`。

   ```env
   PHOTO_HOST_DIR=/Users/你的Mac帳號/SimpleShop/photos
   ```

4. 確保 Docker 能寫入這個目錄，再用原本的專案名稱啟動。用主機端檔案管理器就能看到之後上傳的照片。示範照片仍隨 Spring Boot 打包。

### 使用 Gmail 寄出轉帳通知

1. 在 Google 帳號開啟兩步驟驗證，建立 [應用程式密碼](https://myaccount.google.com/apppasswords)。若帳號由公司或學校管理，是否可用取決於管理員設定。
2. 在現有的 `.env` 填入寄信用的 Gmail，以及去掉空格的 16 碼應用程式密碼。請使用應用程式密碼，並將 `.env` 留在部署主機。

   ```env
   GMAIL_ADDRESS=yourname@gmail.com
   GMAIL_APP_PASSWORD=
   ```

3. 啟動時同時載入 Gmail 設定檔。若你的 Compose 專案名稱不是下列範例，請換成目前正在使用的名稱。

   ```sh
   docker compose -p jjjjkkkkkaaddd -f compose.yaml -f compose.gmail.yaml up --build -d
   ```

   寄件地址就是 `GMAIL_ADDRESS`。Gmail 設定會使用 `smtp.gmail.com:587`、SMTP 驗證和 STARTTLS。只用預設的 `compose.yaml` 啟動時，會維持原本的 Mailpit 或自訂 SMTP 設定。
4. 自己下一張測試訂單，填入可收信的 Email，再用店家帳號把狀態改為「已接單未付款」來驗證收信。

### 上架數量與商品照片

測試模式下，黑皮陶藝會在新版首次啟動時補至 19 件上架商品。既有商品會保留。之後重啟也會保留你的新增及下架結果。每間商店最多同時上架 20 件商品。達上限時再次新增會顯示「已超過上架數量限制」。下架商品會釋放名額，既有商品仍可編輯。升級前已超過 20 件的商店會保留既有商品，須下架至低於 20 件才可再新增。

商品照片與 Logo 支援 JPG、PNG、WebP，單張最大 20 MB。本機版的照片原檔會保存在伺服器的照片 volume。

範例商品照片隨 Spring Boot 後端打包，店家上傳的照片預設存入 `photos` volume，也可使用 `PHOTO_HOST_DIR` 掛載主機資料夾。瀏覽器統一透過 `/api/photos/` 載入。更新舊版時，請在原有的 Compose 專案資料夾更新程式檔並保留 `.env`，再執行 `docker compose up --build -d --remove-orphans`，以移除舊版占用網站埠的前端容器。後端會在啟動時更新既有範例商品的照片路徑。

登入後可在同一個瀏覽器開啟 [http://localhost:5173/api/photos/bouquet.jpg](http://localhost:5173/api/photos/bouquet.jpg) 測試照片路由。若範例照片正常，只有自己上傳的照片缺失，請檢查是否從原 Compose 專案目錄啟動並掛載了原本的 `photos` volume。若原檔已遺失，可在商品列表按「編輯商品」，上傳原照片並儲存。

### 確認選店回填與日曆版已啟動

商城的入口頁包含版本 `line-platform-v9`。建置後可執行 `curl -fsS http://localhost:5186/ | grep line-platform-v9`，確認開啟的連接埠正在提供這一版。用不同瀏覽器設定檔分別登入店家和顧客，顧客下單後先查看店家首頁導航欄的紅色數字，再進「訂單管理」標記已讀。

### 完整重啟並保留現有資料

先把新版內容覆蓋到原本的專案資料夾並保留 `.env`。以下沿用商城 5174、測試信箱 8026。

```sh
docker compose down
WEB_PORT=5174 MAIL_VIEW_PORT=8026 docker compose up --build -d
docker compose ps
```

保留既有 Docker volumes。原本的範例店名會更新，既有商品、訂單與照片留在原商店。兩家店有獨立的 Logo、配色和商品主圖輪播。第三方可在商店總覽進入兩家店。店家帳號只會顯示有管理權限的商店。

## 訂單通知

導覽列約每 4 秒更新目前店面的紅色未讀數。店家收到新單、顧客取消或訂單狀態變更時會有未讀通知。顧客收到店家更新訂單狀態時會有未讀通知。兩邊的「歷史訂單」都會顯示已完成及已取消的訂單。切到對應的訂單頁籤後，該頁籤中的通知會記為已讀。已讀狀態按帳號保存。

顧客的「我的訂單（數量）」另計尚在進行中的訂單。讀完通知後數量繼續顯示，已完成與已取消的訂單會從數量移除，仍可在歷史訂單中查閱。升級前已有的訂單會計入進行中數量，原有未接單訂單也會顯示在店家的未讀數。

## 測試一次完整訂單

1. 客戶在商品列表點進商品，選款式與數量，點「加入購物車」。加入後會提示成功。
2. 在購物車填姓名、電話、Email，點「選擇 7-ELEVEN 取貨門市」，選擇分店。也可手填門市。送出後在「我的訂單」看見「已下單」。
3. 店家登入後到「訂單管理」，在下拉選單改為「已接單未付款」。客戶重新整理後可看到狀態與匯款資訊。系統自動寄出轉帳通知。預設到 [本機 Mailpit 收件匣](http://localhost:8025) 看信。
4. 店家確認收到轉帳後改成「已付款・處理備貨中」。客戶介面顯示「已付款待出貨」。
5. 店家手動改「已出貨」，雙方查詢會看到一致狀態。確認客戶取貨後，店家改「已完成訂單」。
6. 客戶可在尚未收款時取消再重下。店家可在出貨前編輯品項、數量、單價、收件資訊與應收總額。款項不足時訂單回到「已接單未付款」，保留原本已收金額，並顯示應補差額。多收金額會在訂單上顯示，退款由店家自行處理。
7. 平台帳號可切換商店，從「商店設定」授予或移除管理人。輸入既有本機帳號即可加入。建立新店家帳號時需填姓名和至少 12 字元的密碼。平台方可於任何商店上架、編輯或下架商品。

每筆訂單隸屬一家店。庫存按款式維護且只在管理畫面回傳。送單即扣庫存，取消未付款訂單會回補。下架會保留既有訂單資料。收款、出貨與實際取貨由店家確認。

## LINE LIFF

1. 在 LINE Developers 建立 LINE Login channel 與 Web app 類型 LIFF。啟用 `openid`、`profile`。若 channel 尚在開發中，請將測試 LINE 帳號加入 channel 的測試角色。
2. 將網站透過可由 LINE 手機開啟的 HTTPS 網址提供服務，LIFF Endpoint URL 設為網站根網址，例如 `https://shop.example.com/`。在 `.env` 設定 `LINE_CHANNEL_ID`、`LINE_LIFF_ID`、`PUBLIC_URL`，HTTPS 啟用 `COOKIE_SECURE=true`，重新啟動 Compose。對外測試請使用自己的資料庫和帳號。
3. 用自己的 LINE 打開 `https://liff.line.me/<你的 LIFF ID>`，然後在網站登入頁按「使用 LINE 登入」。後端向 LINE 驗證 ID token，首次驗證成功會建立客戶帳號。客戶預設進第一家商店，也可切換商店。
4. 點右上角名稱，在「帳號資料」複製 **LINE 使用者 ID**（由 LINE 簽發的 `sub`，通常是 `U` 開頭）。這個值需在你的 LINE 完成登入後取得。LINE 個人設定中的公開搜尋 ID 可供加好友，帳號權限則以經驗證的 `sub` 判定。
5. 要讓 LINE 帳號成為某店管理人，平台從「商店總覽」找到指定商店，點「新增管理人員」，或由店家在「商店設定 → 管理人員」加入。輸入相同 LINE Provider 的 U 開頭 33 字元使用者 ID。
6. 你的平台主帳號由 `PLATFORM_LINE_SUB` 指定。用同一個「使用 LINE 登入」入口登入後，商店總覽會顯示「平台管理員」。在這裡填另一位使用者的 U 開頭 LINE 使用者 ID，即可授權對方管理所有商店。對方從同一個 LIFF 登出再登入，就會進入平台。這個入口的授權或撤銷只開放給平台主帳號；本機第三方測試帳號可操作平台功能。

有需要每次顯示 LINE 同意頁時，在同一份 `.env` 設定 `LINE_CHANNEL_SECRET` 和 HTTPS `PUBLIC_URL`。到同一個 LINE Login channel 的 **LINE Login → Callback URL** 登記 `https://shop.example.com/api/auth/line-consent/callback`。LIFF Endpoint URL 仍使用 `https://shop.example.com/`。未設定 Channel Secret 時，網站使用原本的 LIFF 登入。請勿把 `.env` 或 Channel Secret 上傳到 Git。

LIFF 參考文件 [LINE Developers](https://developers.line.biz/en/docs/liff/developing-liff-apps/)。

## 7-ELEVEN 電子地圖和 Email

- **門市選擇**使用綠界物流電子地圖。填入綠界提供的 `ECPAY_MERCHANT_ID`。測試環境用 `ECPAY_STAGE=true`。依開通的物流類型設定 `ECPAY_SUBTYPE`，預設 `UNIMARTC2C`，可改為 `UNIMART`。將 `PUBLIC_URL` 設為可達的 HTTPS 網址。正式選店會依手機或桌機開啟 7-ELEVEN 電子地圖。選店回呼會送至 `POST /api/store-map/callback`，畫面核對該次選店識別碼後返回購物車，自動填入門市欄位並保留原已填資料。商家自行安排出貨，地圖只負責選店。設定前仍可手填門市。 [綠界物流開發文件](https://developers.ecpay.com.tw/8795/)

- 切換成正式資料前，建議使用新的 MySQL volume，設 `DEMO_MODE=false`，自訂資料庫密碼與 `ADMIN_USERNAME`、`ADMIN_PASSWORD`（任選至少 12 字元），使用 HTTPS，並在平台建立商店、填入真實匯款資料。現有測試帳號會留在原本的資料庫。照片請與資料庫一併備份。

### 統一超商原生電子地圖

結帳的「開啟 7-ELEVEN 門市查詢」會開啟統一超商原生地圖。按門市確認後返回購物車，自動填入店號、門市名稱、地址，並保留原先輸入的姓名、電話和 Email。使用 Docker 本機測試時，請從 `http://localhost:5186` 開啟商城，預設測試模式會使用公開查詢範例識別碼並帶入本機回傳網址。

自動回填需要統一超商核發的網店參數。於 `.env` 設定 `PCSC_ESHOP_PARENT`、`PCSC_ESHOP_ID`、`PCSC_ESHOP_PASSWORD` 與可供瀏覽器接收跨站 POST 的公開 HTTPS `PUBLIC_URL`。依超商要求登錄 `<PUBLIC_URL>/api/store-map/callback` 為回傳地址。地圖確認後會以 `storeid`、`storename`、`storeaddress`、`TempVar` 回傳。原有綠界設定可繼續使用。

### 訂單與商店配色

店家導覽列的「訂單管理（數量）」顯示進行中的訂單數，紅色數字另顯示未讀。顧客和店家都會在訂單中看到商品照片、數量、單價及小計。店家可點商品明細開啟照片與規格，商品仍在上架時，也能由視窗前往商品頁。新訂單保留下單時的照片與介紹，升級前的訂單會使用仍存在的商品照片。

顧客和店家兩種訂單頁都能同時用關鍵字與日期篩選。點「選擇日期」會彈出日曆，可以選年份、月份，再點日期，或按「查看整月」。訂單日期採台北時區。店家狀態下拉固定提供五個可選狀態，完成訂單會移入歷史分頁，店家可從歷史分頁更正狀態。更改狀態保留原已收款紀錄。移入「已接單，未付款」且有待付款餘額才會寄轉帳提醒。店家在「商店設定 → 網站配色」可選大地米色、藍色白色或活潑黃綠白，儲存後這家店的顧客也會看到。

### 手機及本機測試

私有手機預覽可點「選擇測試門市」，選縣市、分店並按「確認門市」，三個欄位會自動填入。手機上的正式 7-ELEVEN 選店請部署到公開 HTTPS 網址並設定商家資料與回傳路徑。測試門市為示範資料。正式門市選擇由外部電子地圖提供，需設定綠界商家資料及可公開接收 HTTPS POST 的回呼網址。需要手機試用時，可從手機開啟部署後的 HTTPS 網址。

LINE LIFF 測試需要自己的 LINE Login Channel 與 LIFF ID。把 LIFF Endpoint URL 設為可從手機存取的 HTTPS 網址根路徑，開啟 `openid` 和 `profile`。如果 Channel 還在開發中，先把試用者加進 Channel 測試角色。設定 `LINE_CHANNEL_ID`、`LINE_LIFF_ID`、`PUBLIC_URL`、`COOKIE_SECURE=true` 並重啟後端後，用手機 LINE 開啟 `https://liff.line.me/<你的 LIFF ID>`，按「使用 LINE 登入」。Cloud 預覽需要平台帳號授權，正式的 LIFF 和綠界請使用可由外部服務存取的獨立 HTTPS 網址。

### 自動寄送轉帳通知

店家把訂單改成「已接單未付款」後，後端會把訂單編號、應付金額、已收金額與轉帳資訊寄到客戶下單時填的 Email。預設約 5 秒內開始寄送。店家可用「重新整理」查看郵件狀態，SMTP 暫時失敗時會重試。「已交給郵件伺服器」代表設定的 SMTP 已接受該封信。

- **本機測試**使用 Compose 內附的 Mailpit，從 [http://localhost:8025](http://localhost:8025) 查看測試信。信件會保存在本機測試收件匣。若原本的 `.env` 設了其他 SMTP 值，參考 `.env.example` 恢復本機設定，例如埠號 1025、`SMTP_AUTH=false`、`SMTP_STARTTLS=false`。如需更改收件匣網頁埠，設定 `MAIL_VIEW_PORT`。
- **寄到真實信箱**時，請在原專案的 `.env` 設定以下欄位，然後執行 `docker compose up --build -d`。請依郵件供應商指示填寫已驗證的寄件地址及 SMTP 憑證。範例如下，埠號 587 採 STARTTLS。

```dotenv
MAIL_FROM=orders@your-domain.example
SPRING_MAIL_HOST=smtp.your-provider.example
SPRING_MAIL_PORT=587
SPRING_MAIL_USERNAME=your-smtp-account
SPRING_MAIL_PASSWORD=your-smtp-password
SMTP_AUTH=true
SMTP_STARTTLS=true
```

先前因缺少 SMTP 而仍在待寄佇列的通知，更新後會交給目前設定的 SMTP。若使用 Mailpit 測試後再切換成正式 SMTP，請用新訂單測試實際送達。單獨用 Maven 啟動後端時，請用環境變數提供 SMTP 設定，並自行啟動本機測試 SMTP 或使用正式供應商。

## 範例照片

照片來自 Unsplash。 [花束](https://images.unsplash.com/photo-1563241527-3004b7be0ffd) · [花草](https://images.unsplash.com/photo-1457089328109-e5d9bd499191) · [商品照](https://images.unsplash.com/photo-1578500494198-246f612d3b3d) · [珠寶](https://images.unsplash.com/photo-1535632066927-ab7c9ab60908) · [橫幅](https://images.unsplash.com/photo-1487530811176-3780de880c2d)

陶藝範例照片來自 Unsplash。 [陶杯](https://images.unsplash.com/photo-1610701596007-11502861dcfa) · [陶盤](https://images.unsplash.com/photo-1578749556568-bc2c40e68b61) · [花器](https://images.unsplash.com/photo-1490312278390-ab64016e0aa9)
