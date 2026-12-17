// shadcn-vue new-york-v4 (834601f3d2), see LICENSE.txt.
import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';
export function cn(...args: ClassValue[]) { return twMerge(clsx(args)); }
