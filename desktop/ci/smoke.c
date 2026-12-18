/* Axon for Mac: starts the libmpv that was just put together, with no window, and plays a test picture.
 * It declares the few libmpv calls it uses by hand (no headers needed).
 *   smoke /path/to/libmpv.2.dylib
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct { int id; int error; unsigned long long reply; void *data; } ev_t;
typedef struct { int reason; int error; } endfile_t;

typedef void *(*create_t)(void);
typedef int (*init_t)(void *);
typedef int (*setopt_t)(void *, const char *, const char *);
typedef int (*cmd_t)(void *, const char **);
typedef ev_t *(*wait_t)(void *, double);
typedef void (*destroy_t)(void *);
typedef unsigned long (*ver_t)(void);
typedef const char *(*err_t)(int);

int main(int argc, char **argv) {
  void *h = dlopen(argv[1], RTLD_NOW);
  if (!h) { printf("dlopen failed: %s\n", dlerror()); return 2; }
#define SYM(T, n) T n = (T)dlsym(h, #n); if (!n) { printf("missing %s\n", #n); return 3; }
  SYM(create_t, mpv_create) SYM(init_t, mpv_initialize) SYM(setopt_t, mpv_set_option_string)
  SYM(cmd_t, mpv_command) SYM(wait_t, mpv_wait_event) SYM(destroy_t, mpv_terminate_destroy)
  SYM(ver_t, mpv_client_api_version) SYM(err_t, mpv_error_string)
  printf("libmpv client API %lu.%lu\n", mpv_client_api_version() >> 16, mpv_client_api_version() & 0xffff);
  void *m = mpv_create();
  if (!m) { printf("mpv_create failed\n"); return 4; }
  mpv_set_option_string(m, "vo", "null");
  mpv_set_option_string(m, "ao", "null");
  mpv_set_option_string(m, "terminal", "no");
  mpv_set_option_string(m, "config", "no");
  int r = mpv_initialize(m);
  if (r < 0) { printf("mpv_initialize: %s\n", mpv_error_string(r)); return 5; }
  const char *args[] = { "loadfile", "av://lavfi:testsrc=duration=2:size=320x240:rate=15", NULL };
  r = mpv_command(m, args);
  if (r < 0) { printf("loadfile: %s\n", mpv_error_string(r)); return 6; }
  int loaded = 0, ended = -1, reason = -1;
  for (int i = 0; i < 100 && ended < 0; i++) {
    ev_t *e = mpv_wait_event(m, 0.2);
    if (e->id == 8) loaded = 1;
    if (e->id == 7) { endfile_t *f = (endfile_t *)e->data; reason = f->reason; ended = f->error; }
    if (e->id == 1) break;
  }
  printf("file-loaded=%d end-file reason=%d error=%d\n", loaded, reason, ended);
  mpv_terminate_destroy(m);
  if (!loaded || reason != 0) { printf("The test picture did not play to its end\n"); return 7; }
  printf("OK\n");
  return 0;
}
