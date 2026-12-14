declare module 'piexifjs' {
  const piexif: {
    ImageIFD: Record<string, number>;
    GPSIFD: Record<string, number>;
    load(data: string): Record<string, Record<number, unknown> | null>;
    dump(exif: unknown): string;
    insert(exif: string, jpeg: string): string;
    remove(jpeg: string): string;
  };
  export default piexif;
}
