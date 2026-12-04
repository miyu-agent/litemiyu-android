/*
 * talloc.c 编进 PRoot 时用的最小 "replace.h"（tools/build-proot.sh 用）。
 *
 * talloc 原本经 waf 生成 config.h，再由 lib/replace/replace.h 补齐各个平台缺的东西。我们只给 Android 的 bionic（API 24 起）
 * 编 talloc.c 这一个文件，bionic 什么都有，所以这里只放 talloc.c 用到的几个宏，别的一律照标准头文件。
 * 版本号要和 talloc.h 里的一致（talloc.c 开头会核对），由 build-proot.sh 用 -D 给出。
 */
#ifndef LITEMIYU_TALLOC_REPLACE_H
#define LITEMIYU_TALLOC_REPLACE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <errno.h>
#include <unistd.h>
#include <sys/types.h>

#define HAVE_SYS_AUXV_H 1
#define HAVE_GETAUXVAL 1
#define HAVE_INTPTR_T 1
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#define HAVE_VA_COPY 1

#define _PUBLIC_ __attribute__((visibility("default")))
#define PRINTF_ATTRIBUTE(a, b) __attribute__((format(__printf__, a, b)))
#define likely(x) __builtin_expect(!!(x), 1)
#define unlikely(x) __builtin_expect(!!(x), 0)
#define __STRING_LINE1__(s) #s
#define __STRING_LINE2__(s) __STRING_LINE1__(s)
#define __location__ __FILE__ ":" __STRING_LINE2__(__LINE__)
#define discard_const(ptr) ((void *)((uintptr_t)(ptr)))
#define discard_const_p(type, ptr) ((type *)discard_const(ptr))
#ifndef MIN
#define MIN(a, b) ((a) < (b) ? (a) : (b))
#endif

/* bionic 没有 C11 的 memset_s；talloc.c 只拿它把 talloc_realloc_array 新长出来的那一截清零（同 lib/replace 的写法）。 */
static inline int memset_s(void *dest, size_t destsz, int ch, size_t count)
{
	if (dest == NULL)
		return EINVAL;
	if (count > destsz)
		count = destsz;
	memset(dest, ch, count);
	return 0;
}

#endif
