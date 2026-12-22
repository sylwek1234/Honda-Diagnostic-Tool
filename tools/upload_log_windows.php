<?php
// Endpoint odbierający logi diagnostyczne z aplikacji Windows
// (POST z ui/app_log_dialog.py -> core/app_log.py, URL /upload_log.php).
// Zapisuje do katalogu /var/www/honda-diagnostic/diag_logs/
// (oddzielny od logów Androida w /android/diag_logs/).

$targetDir = __DIR__ . '/diag_logs';
if (!is_dir($targetDir)) {
    @mkdir($targetDir, 0777, true);
}

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $raw = file_get_contents('php://input');
    if (!empty($raw)) {
        $stamp = date('Ymd_His');
        $fileName = "windows_log_{$stamp}.log";
        $target = $targetDir . '/' . $fileName;
        file_put_contents($target, $raw);
        // Nadpisz też jako latest.log dla natychmiastowego odczytu
        file_put_contents($targetDir . '/latest.log', $raw);

        header('Content-Type: application/json');
        echo json_encode(['status' => 'ok', 'file' => $fileName, 'size' => strlen($raw)]);
        exit;
    }
}

// GET: pokaż ostatni log lub listę
$latest = $targetDir . '/latest.log';
if (file_exists($latest)) {
    header('Content-Type: text/plain; charset=utf-8');
    readfile($latest);
} else {
    echo "Brak zarejestrowanych logów.";
}
