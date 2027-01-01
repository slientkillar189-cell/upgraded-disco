<?php
$PASSWORD = 'change-me';   // নিজের শক্ত পাসওয়ার্ড দিন
$file = __DIR__ . '/app.json';
$data = is_file($file) ? json_decode(file_get_contents($file), true) : [];
$msg = '';
if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    if ($PASSWORD === 'change-me' || !hash_equals($PASSWORD, (string)($_POST['pass'] ?? ''))) {
        sleep(2);
        $msg = 'পাসওয়ার্ড ভুল, অথবা ফাইলে পাসওয়ার্ড বদলানো হয়নি';
    } else {
        foreach (['breaking', 'ticker', 'name', 'schedule'] as $k) $data[$k] = trim((string)($_POST[$k] ?? ''));
        $data['v'] = time();
        $msg = file_put_contents($file, json_encode($data, JSON_UNESCAPED_UNICODE), LOCK_EX) ? 'পাঠানো হয়েছে' : 'সেভ হয়নি';
    }
}
?><!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>TV কন্ট্রোল</title>
<style>body{font-family:sans-serif;max-width:480px;margin:auto;padding:16px}input,button{width:100%;box-sizing:border-box;padding:12px;margin:6px 0}</style>
<h2>TV কন্ট্রোল</h2><p><?= htmlspecialchars($msg) ?></p>
<form method="post">
<?php foreach (['breaking' => 'ব্রেকিং', 'ticker' => 'টিকার', 'name' => 'নাম ও জায়গা'] as $k => $label): ?>
<label><?= $label ?><input name="<?= $k ?>" value="<?= htmlspecialchars($data[$k] ?? '') ?>"></label>
<?php endforeach ?>
<label>ভিডিও সূচি (প্রতি লাইনে: 2027-01-02 20:00 news.mp4)<textarea name="schedule" rows="6" style="width:100%"><?= htmlspecialchars($data['schedule'] ?? '') ?></textarea></label>
<input type="password" name="pass" placeholder="পাসওয়ার্ড"><button>পাঠান</button>
</form>
