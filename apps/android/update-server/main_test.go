package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"fmt"
	"net/http/httptest"
	"testing"
)

func TestPrivateUpdates(t *testing.T) {
	pub, priv, _ := ed25519.GenerateKey(rand.Reader)
	read, write := sha256.Sum256([]byte("read-test")), sha256.Sum256([]byte("write-test"))
	s := &server{pub: pub, dir: t.TempDir(), readHash: read[:], writeHash: write[:]}
	request := func(method, path, user, password, body string, raw, sig []byte, status int) string {
		t.Helper()
		r := httptest.NewRequest(method, path, bytes.NewBufferString(body))
		r.SetBasicAuth(user, password)
		r.Header.Set("X-Index", base64.StdEncoding.EncodeToString(raw))
		r.Header.Set("X-Signature", base64.StdEncoding.EncodeToString(sig))
		if status == 206 {
			r.Header.Set("Range", "bytes=1-2")
		}
		w := httptest.NewRecorder()
		s.ServeHTTP(w, r)
		if w.Code != status || w.Header().Get("Cache-Control") != "private, no-store, max-age=0" {
			t.Fatalf("%s %s: got %d, want %d", method, path, w.Code, status)
		}
		return w.Body.String()
	}
	manifest := func(v int) ([]byte, []byte) {
		raw := []byte(fmt.Sprintf(`{"version":"0.4.%d","versionCode":%d,"schema":1,"minSdk":26,"abi":"arm64-v8a","package":"io.github.dkv587.qingjian","file":"qingjian-0.4.%d-arm64.apk","sha256":"%x","bytes":4}`, v, v+400, v, sha256.Sum256([]byte("abcd"))))
		return raw, ed25519.Sign(priv, raw)
	}
	raw, sig := manifest(8)
	put := func(offset int, body string, status int) string {
		t.Helper()
		return request("PUT", fmt.Sprintf("/publish?offset=%d", offset), "publish", "write-test", body, raw, sig, status)
	}
	get := func(path string, status int) string {
		return request("GET", path, "qj", "read-test", "", nil, nil, status)
	}
	request("PUT", "/publish?offset=0", "qj", "read-test", "a", raw, sig, 403)
	request("PUT", "/publish?offset=0", "publish", "write-test", "a", raw, []byte("invalid"), 400)
	put(0, "bad!", 422)
	get("/", 404)
	put(0, "ab", 200)
	if request("GET", "/publish", "publish", "write-test", "", raw, sig, 200) != "2" {
		t.Fatal("offset")
	}
	put(0, "cd", 409)
	put(2, "cd", 200)
	for _, path := range []string{"/", "/android-update.json", "/android-update.json.sig", "/qingjian-0.4.8-arm64.apk"} {
		request("GET", path, "qj", "wrong", "", nil, nil, 401)
	}
	if get("/android-update.json", 200) != string(raw) || get("/android-update.json.sig", 200) != string(sig) ||
		get("/qingjian-0.4.8-arm64.apk", 206) != "bc" {
		t.Fatal("download")
	}
	raw, sig = manifest(7)
	put(0, "abcd", 409)
	raw, sig = manifest(9)
	put(0, "ab", 200)
	if get("/", 200) != "abcd" {
		t.Fatal("interrupted upload displaced old version")
	}
	put(2, "cd", 200)
	get("/qingjian-0.4.8-arm64.apk", 404)
	get("/qingjian-0.4.9-arm64.apk", 200)
}

// 即使来自可信签名者，也拒绝版本码不一致、包名不符或包含路径的清单。
func TestSignedMetadata(t *testing.T) {
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	s := &server{pub: pub}
	raw := []byte(`{"version":"0.4.8","versionCode":408,"schema":1,"minSdk":26,"abi":"arm64-v8a","package":"io.github.dkv587.qingjian","file":"qingjian-0.4.8-arm64.apk","sha256":"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef","bytes":4}`)
	for _, change := range [][2]string{
		{"408", "407"}, {"0.4.8", "0.4.8/.."}, {"qingjian-0", "../qingjian-0"},
		{"io.github.dkv587", "dev"}, {"arm64-v8a", "x86_64"}, {"26,", "22,"},
		{`"bytes":4`, `"bytes":0`}, {`"sha256":"0`, `"sha256":"z`},
	} {
		bad := bytes.Replace(raw, []byte(change[0]), []byte(change[1]), 1)
		if s.parse(bad, ed25519.Sign(priv, bad)) != nil {
			t.Errorf("accepted %v", change)
		}
	}
	sig := ed25519.Sign(priv, raw)
	if s.parse(raw, sig) == nil || s.parse(append(raw, ' '), sig) != nil {
		t.Fatal("signature must bind original bytes")
	}
}
