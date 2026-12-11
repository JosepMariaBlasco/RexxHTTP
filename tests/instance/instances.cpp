/* instances.cpp -- several ooRexx interpreter instances, one per thread, in one
 * process, each running driver.rex (RexxHTTP fed through .local), at the same
 * time: what an adapter on BSF4ooRexx does in a servlet container.
 *
 *   c++ -o instances instances.cpp -I<ooRexx>/include -L<ooRexx>/lib -lrexx -lrexxapi -lpthread
 *   ./instances driver.rex N SLEEP OUTDIR
 *
 * Thread i runs "t<i> GET a=<i> - SLEEP OUTDIR/t<i>.txt" when i is even and
 * "t<i> POST - a=body<i>&b=<i> SLEEP OUTDIR/t<i>.txt" when it is odd.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <oorexxapi.h>

static const char *driver, *sleepArg, *outDir;
static pthread_barrier_t start;

static void *run(void *p)
{
    long i = (long)p;
    char args[512];
    if (i % 2 == 0)
        snprintf(args, sizeof args, "t%ld GET a=%ld - %s %s/t%ld.txt", i, i, sleepArg, outDir, i);
    else
        snprintf(args, sizeof args, "t%ld POST - a=body%ld&b=%ld %s %s/t%ld.txt", i, i, i, sleepArg, outDir, i);

    RexxInstance *inst;
    RexxThreadContext *tc;
    if (!RexxCreateInterpreter(&inst, &tc, NULL)) {
        fprintf(stderr, "t%ld: no interpreter instance\n", i);
        return (void *)1;
    }
    pthread_barrier_wait(&start);
    RexxArrayObject a = tc->ArrayOfOne(tc->String(args));
    tc->CallProgram(driver, a);
    long bad = 0;
    if (tc->CheckCondition()) {
        RexxCondition c;
        RexxDirectoryObject d = tc->GetConditionInfo();
        tc->DecodeConditionInfo(d, &c);
        fprintf(stderr, "t%ld: condition %ld.%ld\n", i, (long)c.code / 1000, (long)c.code % 1000);
        bad = 1;
    }
    inst->Terminate();
    return (void *)bad;
}

int main(int argc, char **argv)
{
    if (argc != 5) { fprintf(stderr, "usage: instances driver.rex N SLEEP OUTDIR\n"); return 2; }
    driver = argv[1]; sleepArg = argv[3]; outDir = argv[4];
    int n = atoi(argv[2]);
    pthread_t *t = (pthread_t *)calloc(n, sizeof *t);
    pthread_barrier_init(&start, NULL, n);
    for (long i = 0; i < n; i++) pthread_create(&t[i], NULL, run, (void *)i);
    int bad = 0;
    for (int i = 0; i < n; i++) { void *r; pthread_join(t[i], &r); bad += (int)(long)r; }
    return bad != 0;
}
