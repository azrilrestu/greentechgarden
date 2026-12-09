#!/bin/bash

# Konfigurasi Endpoint & Key Supabase
SUPABASE_URL="http://43.133.155.101:8011"
SUPABASE_KEY="eyJhbGciOiAiSFMyNTYiLCAidHlwIjogIkpXVCJ9.eyJyb2xlIjogImFub24iLCAiaXNzIjogInN1cGFiYXNlIiwgImlhdCI6IDE2MTIxMzc2MDAsICJleHAiOiAxOTI1MzM3NjAwfQ.XQFAXN2VA0-NXdOgeKkTdJpn68DYbFbixlTdlRZGpus"
ENDPOINT="$SUPABASE_URL/rest/v1/sensor_data"

RELAY_ENDPOINT="$SUPABASE_URL/rest/v1/relay_status?pumptype=eq.air&select=ison"

echo "============================================="
echo " Simulasi Alat IoT - Green Tech Garden       "
echo "============================================="
echo "Mengirim data sensor bertahap (40% - 90%)"
echo "Sekaligus mengecek status Pompa Air (ON/OFF)"
echo "Tekan Ctrl+C untuk menghentikan simulasi."
echo "---------------------------------------------"

SOIL_MOISTURE=40

# Nyalakan pompa air di awal simulasi agar kita bisa melihat kapan dia mati
echo "                      ⚡ [SIMULASI] Menyalakan Pompa Air (ON) di awal..."
curl -s -X PATCH "$SUPABASE_URL/rest/v1/relay_status?pumptype=eq.air" \
-H "apikey: $SUPABASE_KEY" \
-H "Authorization: Bearer $SUPABASE_KEY" \
-H "Content-Type: application/json" \
-H "Prefer: return=minimal" \
-d '{"ison": true}' > /dev/null

while true; do
  # Naikkan kelembapan sebesar 1% setiap loop, berurutan 60, 61, 62...
  SOIL_MOISTURE=$(( SOIL_MOISTURE + 1 ))
  if [ $SOIL_MOISTURE -gt 85 ]; then
    SOIL_MOISTURE=60
    
    # Otomatis nyalakan pompa dari script untuk memudahkan testing
    curl -s -X PATCH "$SUPABASE_URL/rest/v1/relay_status?pumptype=eq.air" \
    -H "apikey: $SUPABASE_KEY" \
    -H "Authorization: Bearer $SUPABASE_KEY" \
    -H "Content-Type: application/json" \
    -H "Prefer: return=minimal" \
    -d '{"ison": true}' > /dev/null
    echo "                      ⚡ [SIMULASI] Memaksa Pompa Air menyala (ON) karena tanah kembali kering (60%)"
  fi
  
  # pH tanah (phlevel) antara 5.0 hingga 8.9
  PH_INT=$(( (RANDOM % 4) + 5 ))
  PH_DEC=$(( RANDOM % 10 ))
  PH_LEVEL="$PH_INT.$PH_DEC"

  echo "[$(date +'%H:%M:%S')] 📡 Mengirim: Kelembapan=$SOIL_MOISTURE%, pH=$PH_LEVEL"

  curl -s -X POST "$ENDPOINT" \
  -H "apikey: $SUPABASE_KEY" \
  -H "Authorization: Bearer $SUPABASE_KEY" \
  -H "Content-Type: application/json" \
  -H "Prefer: return=minimal" \
  -d '{
    "soilmoisture": '"$SOIL_MOISTURE"',
    "phlevel": '"$PH_LEVEL"'
  }' > /dev/null

  # Trigger berjalan secara instan di database, jadi kita bisa langsung GET status
  RELAY_RES=$(curl -s -X GET "$RELAY_ENDPOINT" \
  -H "apikey: $SUPABASE_KEY" \
  -H "Authorization: Bearer $SUPABASE_KEY" \
  -H "Content-Type: application/json")

  if echo "$RELAY_RES" | grep -q "true"; then
    echo "                      💧 Status Pompa Air: [ON] (Menyala)"
  else
    echo "                      🛑 Status Pompa Air: [OFF] (Mati)"
  fi

  echo "---------------------------------------------"
  # Jeda 1 detik sesuai permintaan
  sleep 1
done
