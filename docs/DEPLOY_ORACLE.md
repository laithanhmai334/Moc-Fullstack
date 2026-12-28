# Triển khai Mộc với Oracle Cloud và Vercel

Hướng dẫn này đưa backend và PostgreSQL lên một máy ảo Oracle Cloud Always Free. Frontend chạy trên Vercel.

```text
Trình duyệt → Vercel (Next.js) → ngrok (HTTPS) → máy ảo Oracle: Spring Boot → PostgreSQL
```

Trình duyệt chỉ gọi `/api` trên tên miền Vercel. Backend chỉ mở cổng 18080 trên chính máy ảo, còn PostgreSQL không mở cổng ra ngoài.

Mỗi khối lệnh ghi rõ nơi chạy: **máy Windows** (PowerShell) hoặc **máy ảo** (SSH). Thay các giá trị trong dấu `<...>` bằng giá trị của bạn.

## Chuẩn bị

- Tài khoản [Oracle Cloud](https://www.oracle.com/cloud/free/), [ngrok](https://dashboard.ngrok.com/) và [Vercel](https://vercel.com/).
- Kho GitHub chứa bản code cần triển khai. Commit và push các thay đổi trước khi bắt đầu.
- Khóa Cloudinary, Gemini, SMTP và SePay nếu dùng các chức năng này.

Các giới hạn miễn phí cần biết:

| Dịch vụ | Giới hạn |
|---|---|
| Oracle | Tổng cộng 2 OCPU và 12 GB RAM cho máy Ampere A1 |
| ngrok | 1 GB dữ liệu gửi ra mỗi tháng và một tên miền được cấp sẵn |
| Vercel Hobby | Chỉ dùng cho mục đích cá nhân, phi thương mại |

## 1. Tạo máy ảo

1. Trên **máy Windows**, tạo khóa SSH:

   ```powershell
   ssh-keygen -t ed25519 -f $env:USERPROFILE\.ssh\moc_oracle
   Get-Content $env:USERPROFILE\.ssh\moc_oracle.pub
   ```

2. Trong Oracle Cloud, mở **Compute → Instances → Create instance** và chọn:
   - **Image:** Ubuntu 24.04, bản dành cho ARM (aarch64).
   - **Shape:** Ampere, `VM.Standard.A1.Flex`, 2 OCPU và 6 GB RAM.
   - **Networking:** mạng con công khai, có địa chỉ IPv4 công khai.
   - **SSH keys:** dán nội dung file `moc_oracle.pub`.
3. Khi máy ảo ở trạng thái Running, kết nối từ **máy Windows**:

   ```powershell
   ssh -i $env:USERPROFILE\.ssh\moc_oracle ubuntu@<IP-máy-ảo>
   ```

Nếu Oracle báo **Out of host capacity**, khu vực của bạn tạm hết máy. Thử Availability Domain khác hoặc thử lại sau.

Danh sách bảo mật của Oracle chỉ cần cho phép SSH (cổng 22). Không mở cổng 5432, 8080 hoặc 18080. ngrok tự kết nối ra ngoài nên không cần mở thêm cổng.

## 2. Cài Docker

Chạy trên **máy ảo**, theo [hướng dẫn của Docker cho Ubuntu](https://docs.docker.com/engine/install/ubuntu/):

```bash
sudo apt update && sudo apt install -y ca-certificates curl git
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo docker run --rm hello-world
```

## 3. Tải mã nguồn

Trên **máy ảo**:

```bash
git clone <địa-chỉ-kho-GitHub> ~/moc
cd ~/moc
```

Với kho riêng tư, tạo [deploy key](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys) chỉ đọc cho máy ảo.

## 4. Tạo file biến môi trường

Lưu file ngoài thư mục mã nguồn để không commit nhầm. Trên **máy ảo**, tạo các giá trị ngẫu nhiên:

```bash
umask 077
{
  echo "DATABASE_PASSWORD=$(openssl rand -hex 24)"
  echo "AUTH_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')"
  echo "ADMIN_PASSWORD=$(openssl rand -hex 12)"
  echo "ADMIN_EMAIL=<email-quản-trị>"
  echo "ADMIN_TOTP_SECRETS='{\"<email-quản-trị>\":\"$(head -c 20 /dev/urandom | base32)\"}'"
} > ~/moc.env
nano ~/moc.env
```

Trong `nano`, thay `<email-quản-trị>` ở cả hai chỗ rồi thêm các dòng cần dùng:

```dotenv
CLOUDINARY_URL='cloudinary://...'
GEMINI_REVIEW_API_KEY='...'

PASSWORD_RESET_ORIGIN=https://<tên-dự-án>.vercel.app
PASSWORD_RESET_FROM=<địa-chỉ-gửi-đã-xác-thực>
SMTP_HOST=...
SMTP_PORT=587
SMTP_USERNAME='...'
SMTP_PASSWORD='...'

SEPAY_VA_ENABLED=false
SEPAY_VA_API_TOKEN='...'
SEPAY_VA_BANK_ACCOUNT_ID='...'
SEPAY_VA_WEBHOOK_KEY='...'
```

| Biến | Yêu cầu |
|---|---|
| `DATABASE_PASSWORD` | Chỉ có tác dụng khi tạo database lần đầu. Đổi dòng này về sau không đổi mật khẩu của database đã có. |
| `AUTH_JWT_SECRET` | Base64, ít nhất 32 byte. Đổi khóa thì mọi người phải đăng nhập lại. |
| `ADMIN_PASSWORD` | 12–72 ký tự. Chỉ dùng khi email quản trị chưa có trong database. |
| `ADMIN_TOTP_SECRETS` | JSON ánh xạ email quản trị sang khóa Base32 32 ký tự. Mỗi quản trị viên cần một mục. |

Giữ dấu nháy đơn quanh giá trị có ký tự đặc biệt, vì Compose coi `$` là biến.

Nhập khóa Base32 của từng quản trị viên vào ứng dụng xác thực (Google Authenticator hoặc tương tự), chọn loại **dựa trên thời gian**. Lưu bản sao của `~/moc.env` trong trình quản lý mật khẩu.

Để `SEPAY_VA_ENABLED=false` cho đến bước 8.

## 5. Khởi động database và chuyển dữ liệu

Trên **máy ảo**, đặt lệnh tắt dùng cho các bước sau:

```bash
echo "alias moc='sudo docker compose --project-name moc-production --env-file ~/moc.env -f ~/moc/compose.production.yaml'" >> ~/.bashrc
source ~/.bashrc
moc up -d --wait database
```

**Bắt đầu với dữ liệu mẫu:** chuyển thẳng sang bước 6. Flyway tạo bảng và danh mục mẫu khi backend khởi động.

**Giữ dữ liệu trong database `moc` trên máy Windows:** làm các bước sau trước khi backend chạy lần đầu.

1. Dừng backend trên máy Windows, rồi tạo bản sao. Lệnh sẽ hỏi mật khẩu PostgreSQL:

   ```powershell
   & 'C:\Program Files\PostgreSQL\16\bin\pg_dump.exe' -h localhost -U postgres -d moc -Fc --no-owner --no-privileges -f $env:TEMP\moc.dump
   scp -i $env:USERPROFILE\.ssh\moc_oracle $env:TEMP\moc.dump ubuntu@<IP-máy-ảo>:moc.dump
   ```

2. Khôi phục trên **máy ảo**:

   ```bash
   moc exec -T database pg_restore -U moc -d moc --no-owner --no-privileges --exit-on-error < ~/moc.dump
   ```

3. Bản sao chứa thông tin khách hàng. Sau khi kiểm tra dữ liệu, xóa `moc.dump` ở cả hai máy.

Lưu ý khi chuyển dữ liệu:

- Tài khoản quản trị giữ mật khẩu cũ. Email của từng tài khoản quản trị phải có trong `ADMIN_TOTP_SECRETS`.
- Ảnh tải lên trước khi dùng Cloudinary nằm trong `D:\Moc-data\product-images` và không có trong bản sao database. Chép thư mục đó sang `~/product-images` bằng `scp -r`. Sau bước 6, chạy:

  ```bash
  moc cp ~/product-images/. backend:/app/uploads/product-images/
  moc exec -u root backend chown -R moc:moc /app/uploads/product-images
  ```

## 6. Chạy backend

Trên **máy ảo**:

```bash
moc up -d --build
moc logs -f backend
```

Lần dựng đầu tiên mất vài phút. Khi log báo `Started`, nhấn `Ctrl+C` rồi kiểm tra:

```bash
curl -i http://127.0.0.1:18080/api/health
curl -s 'http://127.0.0.1:18080/api/products?size=1'
```

Lệnh đầu phải trả về `200`. Lệnh sau phải trả về một sản phẩm, tức là backend đọc được database. Cả hai container tự khởi động lại khi máy ảo khởi động lại.

## 7. Mở HTTPS bằng ngrok

Tắt ngrok trên máy Windows trước, vì gói miễn phí chỉ có một tên miền. Lấy tên miền và authtoken trong [bảng điều khiển ngrok](https://dashboard.ngrok.com/).

Trên **máy ảo**:

```bash
cd ~
curl -fLO https://bin.equinox.io/c/bNyj1mQVY4c/ngrok-v3-stable-linux-arm64.tgz
sudo tar xzf ngrok-v3-stable-linux-arm64.tgz -C /usr/local/bin
mkdir -p ~/.config/ngrok
nano ~/.config/ngrok/ngrok.yml
```

Nội dung file:

```yaml
version: 3

agent:
  authtoken: <authtoken>

endpoints:
  - name: moc
    url: https://<tên-miền-ngrok>
    upstream:
      url: 18080
```

Cài ngrok thành dịch vụ để tự chạy cùng máy ảo:

```bash
chmod 600 ~/.config/ngrok/ngrok.yml
ngrok config check
sudo ngrok service install --config "$HOME/.config/ngrok/ngrok.yml"
sudo ngrok service start
curl -i https://<tên-miền-ngrok>/api/health
```

Nếu có tên miền riêng, có thể thay ngrok bằng [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) trỏ vào `http://localhost:18080`.

## 8. Cấu hình Vercel và SePay

1. Trong Vercel, nhập kho GitHub và đặt **Root Directory** là `frontend`.
2. Thêm biến môi trường cho Production:

   | Biến | Giá trị |
   |---|---|
   | `API_INTERNAL_URL` | `https://<tên-miền-ngrok>`, không có `/api` hoặc dấu `/` ở cuối |
   | `CATALOG_IMAGE_CLOUD` | Tên kho Cloudinary, sau khi đã đưa ảnh mẫu lên theo [README](../README.md#lưu-ảnh-sản-phẩm-trên-cloudinary) |
   | `ROBOFLOW_API_KEY` | Tùy chọn, dùng cho phân tích ảnh da |
   | `NEXT_PUBLIC_MOC_*` | Tùy chọn, thông tin liên hệ ở chân trang |

3. **Deploy lại** sau khi đổi biến. Next.js ghi `API_INTERNAL_URL` vào bản dựng, nên bản cũ vẫn gọi địa chỉ cũ.
4. Nếu dùng SePay, đặt địa chỉ webhook trong SePay là:

   ```text
   https://<tên-dự-án>.vercel.app/api/payments/sepay/va-webhook
   ```

5. Tắt SePay ở backend trên máy Windows (`SEPAY_VA_ENABLED=false`), rồi đặt `SEPAY_VA_ENABLED=true` trong `~/moc.env` và chạy `moc up -d` trên máy ảo.

Chỉ một backend được bật SePay với cùng một tài khoản. Nếu cả hai máy có cùng dữ liệu và cùng bật SePay, cả hai có thể cùng xử lý một yêu cầu hoàn tiền.

Phân tích ảnh da còn cần dịch vụ `skin-inference`, chưa có trong `compose.production.yaml`. Bảng câu hỏi da hoạt động độc lập.

## 9. Kiểm tra sau khi triển khai

Dùng tài khoản và đơn hàng thử trên địa chỉ Vercel:

- [ ] Trang chủ và trang sản phẩm hiện dữ liệu, ảnh tải được.
- [ ] Đăng ký và đăng nhập tài khoản khách.
- [ ] Đăng nhập quản trị với mã 6 số.
- [ ] Đặt một đơn COD rồi hủy.
- [ ] Tạo một đơn SePay thử và nhận được xác nhận thanh toán.
- [ ] Gửi yêu cầu quên mật khẩu và nhận được email.
- [ ] Tải lên một ảnh sản phẩm.
- [ ] Gửi một đánh giá thử. Đánh giá được công khai hoặc chuyển cho quản trị viên sau khi kiểm duyệt nền.
- [ ] Khởi động lại máy ảo bằng `sudo reboot`, sau đó địa chỉ Vercel vẫn hoạt động.

## Cập nhật phiên bản

Sao lưu trước, vì Flyway có thể thay đổi database và không tự quay lại. Trên **máy ảo**:

```bash
mkdir -p ~/backups && chmod 700 ~/backups
moc exec -T database pg_dump -U moc -d moc -Fc > ~/backups/moc-$(date +%F-%H%M).dump
cd ~/moc && git pull --ff-only
moc up -d --build
curl -i http://127.0.0.1:18080/api/health
```

Vercel tự deploy frontend khi có commit mới trên nhánh production. Khi đổi API, cập nhật backend trước.

Workflow **Deploy backend on Windows runner** chỉ dành cho máy Windows và không cập nhật máy ảo Oracle.

## Sao lưu

Tạo bản sao mỗi ngày lúc 2 giờ sáng giờ Việt Nam (19:00 UTC) và giữ 7 ngày. Trên **máy ảo**:

```bash
mkdir -p ~/backups && chmod 700 ~/backups
cat > ~/backup-moc.sh <<'EOF'
#!/bin/bash
set -euo pipefail
umask 077
file="$HOME/backups/moc-$(date +%F).dump"
sudo docker compose --project-name moc-production --env-file "$HOME/moc.env" \
  -f "$HOME/moc/compose.production.yaml" exec -T database pg_dump -U moc -d moc -Fc > "$file.tmp"
mv "$file.tmp" "$file"
find "$HOME/backups" -name 'moc-*.dump' -mtime +7 -delete
EOF
chmod 700 ~/backup-moc.sh && ~/backup-moc.sh && ls -lh ~/backups
(crontab -l 2>/dev/null; echo "0 19 * * * $HOME/backup-moc.sh") | crontab -
```

Thường xuyên chép bản sao về máy khác. Oracle có thể thu hồi máy ảo miễn phí nếu trong 7 ngày CPU, mạng và RAM đều dưới 20%. Cấu hình 6 GB RAM giúp mức dùng RAM dễ vượt ngưỡng này hơn 12 GB, nhưng không bảo đảm.

## Xử lý sự cố

| Hiện tượng | Cách xử lý |
|---|---|
| Backend khởi động lại liên tục | Chạy `moc logs --tail 100 backend`. Thường do `ADMIN_PASSWORD` ngắn hơn 12 ký tự, hoặc `AUTH_JWT_SECRET`, `ADMIN_TOTP_SECRETS` sai định dạng. |
| `password authentication failed` | `DATABASE_PASSWORD` đã đổi sau khi tạo database. Đặt lại mật khẩu cũ. |
| Trang mở được nhưng không có sản phẩm | Kiểm tra `sudo systemctl status ngrok`, địa chỉ `/api/health` qua ngrok, rồi `API_INTERNAL_URL` và bản deploy mới nhất trên Vercel. |
| Admin báo chưa cấu hình xác thực hai bước | Thêm email đó vào `ADMIN_TOTP_SECRETS` rồi chạy `moc up -d`. |
| Mã 6 số bị từ chối | Kiểm tra giờ trên điện thoại. Mỗi mã chỉ dùng được một lần. |
| Đánh giá luôn ở trạng thái chưa kiểm tra được | Kiểm tra `GEMINI_REVIEW_API_KEY` và tìm `Gemini` trong log của backend. |
| Nhiều người cùng bị báo "Quá nhiều lần thử" | Sau Vercel và ngrok, backend thấy mọi khách từ cùng một IP, nên giới hạn theo IP tính chung cho cả trang. Chờ 10 phút. |

Không chạy `moc down -v`, vì `-v` xóa toàn bộ database và ảnh.
