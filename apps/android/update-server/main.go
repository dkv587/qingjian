// 私人更新站。只监听本机，TLS 由 Caddy 终止。服务端只保存凭据摘要与清单公钥。
package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/x509"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"sync"
	"time"
)

const chunk = 2 << 20
const maxIndex = 16 << 10

type server struct {
	dir                 string
	pub                 ed25519.PublicKey
	readHash, writeHash []byte
	upload              sync.Mutex
}

type release struct {
	Schema, VersionCode, MinSDK         int
	Version, File, SHA256, Package, ABI string
	Bytes                               int64
	raw, sig                            []byte
}

var versionPattern = regexp.MustCompile(`^([0-9]{1,5})\.([0-9]{1,2})\.([0-9]{1,2})$`)

func (s *server) parse(raw, sig []byte) *release {
	var r release
	if len(raw) > maxIndex || !ed25519.Verify(s.pub, raw, sig) || json.Unmarshal(raw, &r) != nil {
		return nil
	}
	parts := versionPattern.FindStringSubmatch(r.Version)
	if parts == nil {
		return nil
	}
	code := 0
	for _, p := range parts[1:] {
		n, _ := strconv.Atoi(p)
		code = code*100 + n
	}
	digest, err := hex.DecodeString(r.SHA256)
	if r.Schema != 1 || r.Package != "io.github.dkv587.qingjian" || r.ABI != "arm64-v8a" ||
		r.MinSDK < 26 || code != r.VersionCode || code < 1 || r.File != "qingjian-"+r.Version+"-arm64.apk" ||
		r.Bytes < 1 || r.Bytes > 512<<20 || err != nil || len(digest) != 32 {
		return nil
	}
	r.raw, r.sig = raw, sig
	return &r
}

func (r *release) header() []byte {
	return bytes.Join([][]byte{binary.BigEndian.AppendUint32(nil, uint32(len(r.raw))), r.raw, r.sig}, nil)
}

// 同一文件包含长度、签名清单与 APK。打开的下载持有原文件，发布时原子替换整份内容。
func (s *server) read(f *os.File) *release {
	var n uint32
	if binary.Read(f, binary.BigEndian, &n) != nil || n > maxIndex {
		return nil
	}
	b := make([]byte, int(n)+ed25519.SignatureSize)
	if _, err := io.ReadFull(f, b); err != nil {
		return nil
	}
	return s.parse(b[:n], b[n:])
}

func authorized(r *http.Request, user string, want []byte) bool {
	u, p, ok := r.BasicAuth()
	sum := sha256.Sum256([]byte(p))
	return ok && p != "" && u == user && subtle.ConstantTimeCompare(sum[:], want) == 1
}

func (s *server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "private, no-store, max-age=0")
	w.Header().Set("Vary", "Authorization")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Referrer-Policy", "no-referrer")
	if r.URL.Path == "/publish" {
		if !authorized(r, "publish", s.writeHash) {
			w.WriteHeader(403)
			return
		}
		s.publish(w, r)
		return
	}
	if !authorized(r, "qj", s.readHash) {
		w.Header().Set("WWW-Authenticate", `Basic realm="Qingjian"`)
		w.WriteHeader(401)
		return
	}
	if r.Method != "GET" && r.Method != "HEAD" {
		w.WriteHeader(405)
		return
	}
	f, err := os.Open(filepath.Join(s.dir, "current"))
	if err != nil {
		http.NotFound(w, r)
		return
	}
	defer f.Close()
	rel := s.read(f)
	if rel == nil {
		w.WriteHeader(500)
		return
	}
	switch r.URL.Path {
	case "/android-update.json":
		w.Header().Set("Content-Type", "application/json")
		w.Write(rel.raw)
	case "/android-update.json.sig":
		w.Header().Set("Content-Type", "application/octet-stream")
		w.Write(rel.sig)
	case "/", "/" + rel.File:
		w.Header().Set("Content-Type", "application/vnd.android.package-archive")
		w.Header().Set("Content-Disposition", `attachment; filename="`+rel.File+`"`)
		w.Header().Set("ETag", strconv.Quote(rel.SHA256))
		http.ServeContent(w, r, rel.File, time.Time{}, io.NewSectionReader(f, int64(len(rel.header())), rel.Bytes))
	default:
		http.NotFound(w, r)
	}
}

func (s *server) publish(w http.ResponseWriter, r *http.Request) {
	if r.Method != "PUT" && r.Method != "GET" {
		w.WriteHeader(405)
		return
	}
	raw, _ := base64.StdEncoding.DecodeString(r.Header.Get("X-Index"))
	sig, _ := base64.StdEncoding.DecodeString(r.Header.Get("X-Signature"))
	rel := s.parse(raw, sig)
	if rel == nil {
		w.WriteHeader(400)
		return
	}
	s.upload.Lock()
	defer s.upload.Unlock()
	current := filepath.Join(s.dir, "current")
	if f, err := os.Open(current); err == nil {
		prev := s.read(f)
		f.Close()
		if prev == nil {
			w.WriteHeader(500)
			return
		}
		if bytes.Equal(prev.raw, raw) {
			fmt.Fprint(w, rel.Bytes)
			return
		}
		if rel.VersionCode <= prev.VersionCode {
			w.WriteHeader(409)
			return
		}
	} else if !os.IsNotExist(err) {
		w.WriteHeader(500)
		return
	}
	part := filepath.Join(s.dir, "pending")
	f, err := os.OpenFile(part, os.O_CREATE|os.O_RDWR, 0600)
	if err != nil {
		w.WriteHeader(500)
		return
	}
	defer f.Close()
	header := rel.header()
	start := int64(len(header))
	n, err := f.Seek(0, io.SeekEnd)
	if err != nil {
		w.WriteHeader(500)
		return
	}
	prefix := make([]byte, len(header))
	f.ReadAt(prefix, 0)
	offset := n - start
	same := bytes.Equal(prefix, header) && offset >= 0 && offset < rel.Bytes
	if !same {
		offset = 0
	}
	if r.Method == "GET" {
		fmt.Fprint(w, offset)
		return
	}
	want, err := strconv.ParseInt(r.URL.Query().Get("offset"), 10, 64)
	if err != nil || want != offset {
		w.WriteHeader(409)
		return
	}
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, chunk))
	if err != nil || len(data) == 0 || offset+int64(len(data)) > rel.Bytes {
		w.WriteHeader(400)
		return
	}
	if !same {
		if f.Truncate(0) != nil {
			w.WriteHeader(500)
			return
		}
		if _, err = f.WriteAt(header, 0); err != nil {
			w.WriteHeader(500)
			return
		}
	}
	if _, err = f.WriteAt(data, start+offset); err != nil || f.Sync() != nil {
		w.WriteHeader(500)
		return
	}
	offset += int64(len(data))
	if offset == rel.Bytes {
		h := sha256.New()
		_, err = io.Copy(h, io.NewSectionReader(f, start, rel.Bytes))
		if err != nil || hex.EncodeToString(h.Sum(nil)) != rel.SHA256 {
			os.Remove(part)
			w.WriteHeader(422)
			return
		}
		if os.Rename(part, current) != nil {
			w.WriteHeader(500)
			return
		}
	}
	fmt.Fprint(w, offset)
}

func main() {
	raw, err := os.ReadFile("/opt/qingjian-update/update-public.pem")
	if err != nil {
		log.Fatal(err)
	}
	block, _ := pem.Decode(raw)
	if block == nil {
		log.Fatal("missing public key")
	}
	key, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		log.Fatal(err)
	}
	read, _ := hex.DecodeString(os.Getenv("READ_SHA256"))
	write, _ := hex.DecodeString(os.Getenv("WRITE_SHA256"))
	if len(read) != 32 || len(write) != 32 || bytes.Equal(read, write) {
		log.Fatal("invalid credentials")
	}
	s := &server{dir: "/var/lib/qingjian-update", pub: key.(ed25519.PublicKey), readHash: read, writeHash: write}
	srv := &http.Server{Addr: "127.0.0.1:18447", Handler: s, ReadHeaderTimeout: 10 * time.Second, ReadTimeout: 2 * time.Minute, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 32768}
	log.Fatal(srv.ListenAndServe())
}
