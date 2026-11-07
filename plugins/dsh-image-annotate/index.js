/** Host half of the image-annotation bundle; the Client module owns the rendering. */
export const name = '@local/dsh-image-annotate';

/** No Host service is required: the annotations travel with the user's own message text. */
export function apply() {}
